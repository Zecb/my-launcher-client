using System.Net;
using System.Text.Json;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed class NewsService : INewsService
{
    private const int MaximumBytes = 512 * 1024;
    private readonly HttpClient _httpClient;
    private readonly Uri _newsUri;
    private readonly string _cachePath;
    private readonly ILogger<NewsService> _logger;

    public NewsService(HttpClient httpClient, Uri newsUri, ILogger<NewsService> logger, string? cacheDirectory = null)
    {
        if (newsUri.Scheme != Uri.UriSchemeHttps)
        {
#if DEBUG
            if (!(newsUri.Scheme == Uri.UriSchemeHttp && newsUri.IsLoopback))
#endif
                throw new LauncherException("NEWS-INSECURE", "Адрес новостей должен использовать HTTPS.");
        }

        _httpClient = httpClient;
        _newsUri = newsUri;
        _logger = logger;
        _cachePath = Path.Combine(cacheDirectory ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "MyClientLauncher", "cache"), "news.json");
    }

    public async Task<NewsDocument> GetAsync(CancellationToken cancellationToken)
    {
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeout.CancelAfter(TimeSpan.FromSeconds(15));
        try
        {
            using var response = await _httpClient.GetAsync(_newsUri, HttpCompletionOption.ResponseHeadersRead, timeout.Token).ConfigureAwait(false);
            response.EnsureSuccessStatusCode();
            if (response.Content.Headers.ContentLength is > MaximumBytes)
                throw new InvalidDataException("News response is too large.");
            var bytes = await ReadLimitedAsync(response, timeout.Token).ConfigureAwait(false);
            var document = ParseAndValidate(bytes);
            Directory.CreateDirectory(Path.GetDirectoryName(_cachePath)!);
            await File.WriteAllBytesAsync(_cachePath + ".tmp", bytes, timeout.Token).ConfigureAwait(false);
            File.Move(_cachePath + ".tmp", _cachePath, overwrite: true);
            return document;
        }
        catch (Exception exception) when (
            exception is HttpRequestException or InvalidDataException or JsonException ||
            exception is TaskCanceledException && !cancellationToken.IsCancellationRequested)
        {
            _logger.LogWarning(exception, "News download failed; cached document will be used");
            if (!File.Exists(_cachePath)) return new NewsDocument(1, []);
            return ParseAndValidate(await File.ReadAllBytesAsync(_cachePath, cancellationToken).ConfigureAwait(false));
        }
    }

    private static NewsDocument ParseAndValidate(byte[] bytes)
    {
        var document = JsonSerializer.Deserialize<NewsDocument>(bytes, JsonDefaults.Strict)
            ?? throw new InvalidDataException("News document is empty.");
        if (document.SchemaVersion != 1) throw new InvalidDataException("Unknown news schema.");
        if (document.Items.Count > 100) throw new InvalidDataException("Too many news items.");
        foreach (var item in document.Items)
        {
            if (string.IsNullOrWhiteSpace(item.Id) || string.IsNullOrWhiteSpace(item.Title) || item.Body.Length > 32_768)
                throw new InvalidDataException("Invalid news item.");
            if (item.Body.Contains('<') || item.Body.Contains('>'))
                throw new InvalidDataException("HTML is not allowed in news.");
            if (item.Url is { Scheme: not "https" })
                throw new InvalidDataException("News links must use HTTPS.");
        }

        return document;
    }

    private static async Task<byte[]> ReadLimitedAsync(HttpResponseMessage response, CancellationToken cancellationToken)
    {
        await using var input = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
        await using var output = new MemoryStream();
        var buffer = new byte[16 * 1024];
        while (true)
        {
            var read = await input.ReadAsync(buffer, cancellationToken).ConfigureAwait(false);
            if (read == 0) break;
            if (output.Length + read > MaximumBytes) throw new InvalidDataException("News response is too large.");
            await output.WriteAsync(buffer.AsMemory(0, read), cancellationToken).ConfigureAwait(false);
        }

        return output.ToArray();
    }
}
