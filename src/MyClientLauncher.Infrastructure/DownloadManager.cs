using System.Diagnostics;
using System.Net;
using System.Net.Http.Headers;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed class DownloadManager : IDownloadManager, IDisposable
{
    private readonly HttpClient _httpClient;
    private readonly IHashService _hashService;
    private readonly ILogger<DownloadManager> _logger;
    private readonly SemaphoreSlim _parallelism;
    private readonly int _maximumAttempts;
    private readonly bool _ownsClient;

    public DownloadManager(
        HttpClient httpClient,
        IHashService hashService,
        ILogger<DownloadManager> logger,
        int maximumParallelDownloads = 4,
        int maximumAttempts = 4,
        bool ownsClient = false)
    {
        ArgumentOutOfRangeException.ThrowIfLessThan(maximumParallelDownloads, 1);
        ArgumentOutOfRangeException.ThrowIfGreaterThan(maximumParallelDownloads, 8);
        ArgumentOutOfRangeException.ThrowIfLessThan(maximumAttempts, 1);
        ArgumentOutOfRangeException.ThrowIfGreaterThan(maximumAttempts, 5);
        _httpClient = httpClient;
        _hashService = hashService;
        _logger = logger;
        _parallelism = new SemaphoreSlim(maximumParallelDownloads, maximumParallelDownloads);
        _maximumAttempts = maximumAttempts;
        _ownsClient = ownsClient;
    }

    public async Task<DownloadResult> DownloadAsync(
        DownloadRequest request,
        IProgress<UpdateProgress>? progress,
        CancellationToken cancellationToken)
    {
        ValidateUri(request.Source);
        await _parallelism.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            return await DownloadCoreAsync(request, progress, cancellationToken).ConfigureAwait(false);
        }
        finally
        {
            _parallelism.Release();
        }
    }

    public Task CleanupStalePartsAsync(string rootDirectory, TimeSpan maximumAge, CancellationToken cancellationToken)
    {
        if (!Directory.Exists(rootDirectory)) return Task.CompletedTask;
        var threshold = DateTime.UtcNow - maximumAge;
        foreach (var file in Directory.EnumerateFiles(rootDirectory, "*.part", SearchOption.AllDirectories))
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (File.GetLastWriteTimeUtc(file) < threshold)
            {
                try { File.Delete(file); }
                catch (IOException exception) { _logger.LogWarning(exception, "Could not delete stale part file {PartFile}", file); }
            }
        }

        return Task.CompletedTask;
    }

    public void Dispose()
    {
        _parallelism.Dispose();
        if (_ownsClient) _httpClient.Dispose();
    }

    private async Task<DownloadResult> DownloadCoreAsync(
        DownloadRequest request,
        IProgress<UpdateProgress>? progress,
        CancellationToken cancellationToken)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(request.DestinationPath)
            ?? throw new ArgumentException("Destination must include a directory.", nameof(request)));
        var partPath = request.DestinationPath + ".part";
        Exception? lastError = null;

        for (var attempt = 1; attempt <= _maximumAttempts; attempt++)
        {
            cancellationToken.ThrowIfCancellationRequested();
            try
            {
                var result = await DownloadAttemptAsync(request, partPath, attempt, progress, cancellationToken).ConfigureAwait(false);
                if (request.ExpectedSize is { } expectedSize && result.BytesWritten != expectedSize)
                    throw new InvalidDataException($"Content length mismatch. Expected {expectedSize}, got {result.BytesWritten}.");

                if (request.ExpectedSha256 is { Length: > 0 } expectedHash)
                {
                    var actualHash = await _hashService.ComputeFileSha256Async(partPath, cancellationToken).ConfigureAwait(false);
                    if (!string.Equals(actualHash, expectedHash, StringComparison.Ordinal))
                        throw new InvalidDataException("SHA-256 mismatch.");
                }

                File.Move(partPath, request.DestinationPath, overwrite: true);
                return result;
            }
            catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
            {
                throw;
            }
            catch (HttpRequestException exception) when (exception.StatusCode is HttpStatusCode.Forbidden or HttpStatusCode.NotFound)
            {
                throw new LauncherException("HTTP-NOT-AVAILABLE", $"Файл недоступен на сервере ({(int)exception.StatusCode.Value}).", exception);
            }
            catch (Exception exception) when (attempt < _maximumAttempts)
            {
                lastError = exception;
                _logger.LogWarning(exception, "Download attempt {Attempt}/{MaximumAttempts} failed for {Uri}", attempt, _maximumAttempts, request.Source);
                if (exception is InvalidDataException && File.Exists(partPath)) File.Delete(partPath);
                await Task.Delay(TimeSpan.FromMilliseconds(300 * Math.Pow(2, attempt - 1)), cancellationToken).ConfigureAwait(false);
            }
            catch (Exception exception)
            {
                lastError = exception;
                break;
            }
        }

        throw new LauncherException("DOWNLOAD-FAILED", "Не удалось загрузить файл после нескольких попыток.", lastError);
    }

    private async Task<DownloadResult> DownloadAttemptAsync(
        DownloadRequest request,
        string partPath,
        int attempt,
        IProgress<UpdateProgress>? progress,
        CancellationToken cancellationToken)
    {
        var existingLength = File.Exists(partPath) ? new FileInfo(partPath).Length : 0L;
        using var message = new HttpRequestMessage(HttpMethod.Get, request.Source);
        if (existingLength > 0) message.Headers.Range = new RangeHeaderValue(existingLength, null);

        using var response = await _httpClient.SendAsync(message, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
        if (response.StatusCode == HttpStatusCode.TooManyRequests || (int)response.StatusCode >= 500)
        {
            var delay = GetRetryAfter(response.Headers.RetryAfter);
            if (delay > TimeSpan.Zero) await Task.Delay(delay, cancellationToken).ConfigureAwait(false);
            throw new HttpRequestException($"Transient HTTP {(int)response.StatusCode}.", null, response.StatusCode);
        }

        response.EnsureSuccessStatusCode();
        var resumed = existingLength > 0 && response.StatusCode == HttpStatusCode.PartialContent;
        if (existingLength > 0 && !resumed)
        {
            existingLength = 0;
            File.Delete(partPath);
        }

        var advertisedRemaining = response.Content.Headers.ContentLength;
        if (request.ExpectedSize is { } expected && advertisedRemaining is { } advertised && existingLength + advertised != expected)
            throw new InvalidDataException($"Server Content-Length does not match expected size for {request.Source}.");

        await using var source = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
        await using var destination = new FileStream(
            partPath,
            resumed ? FileMode.Append : FileMode.Create,
            FileAccess.Write,
            FileShare.None,
            1024 * 128,
            FileOptions.Asynchronous | FileOptions.SequentialScan);
        var buffer = new byte[1024 * 128];
        var stopwatch = Stopwatch.StartNew();
        var total = existingLength;
        while (true)
        {
            var read = await source.ReadAsync(buffer, cancellationToken).ConfigureAwait(false);
            if (read == 0) break;
            await destination.WriteAsync(buffer.AsMemory(0, read), cancellationToken).ConfigureAwait(false);
            total += read;
            var speed = total - existingLength <= 0 ? 0 : (total - existingLength) / Math.Max(0.001, stopwatch.Elapsed.TotalSeconds);
            var percentage = request.ExpectedSize is > 0 ? total * 100d / request.ExpectedSize.Value : 0;
            progress?.Report(new UpdateProgress(
                LauncherState.DownloadingClientFiles,
                $"Загрузка {Path.GetFileName(request.DestinationPath)}",
                percentage,
                percentage,
                total,
                request.ExpectedSize,
                speed,
                Path.GetFileName(request.DestinationPath)));
        }

        await destination.FlushAsync(cancellationToken).ConfigureAwait(false);
        destination.Flush(flushToDisk: true);
        return new DownloadResult(total, resumed, attempt);
    }

    private static TimeSpan GetRetryAfter(RetryConditionHeaderValue? retryAfter)
    {
        if (retryAfter?.Delta is { } delta) return delta > TimeSpan.FromSeconds(30) ? TimeSpan.FromSeconds(30) : delta;
        if (retryAfter?.Date is { } date) return date - DateTimeOffset.UtcNow is { } value && value > TimeSpan.Zero
            ? (value > TimeSpan.FromSeconds(30) ? TimeSpan.FromSeconds(30) : value)
            : TimeSpan.Zero;
        return TimeSpan.Zero;
    }

    private static void ValidateUri(Uri uri)
    {
        if (uri.Scheme == Uri.UriSchemeHttps) return;
#if DEBUG
        if (uri.Scheme == Uri.UriSchemeHttp && uri.IsLoopback) return;
#endif
        throw new LauncherException("HTTP-INSECURE", "Загрузка по небезопасному HTTP запрещена.");
    }
}
