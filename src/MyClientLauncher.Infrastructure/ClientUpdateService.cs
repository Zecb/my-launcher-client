using System.Text.Json;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed record ClientUpdateServiceOptions(
    Uri ManifestUri,
    Uri SignatureUri,
    string ClientRoot,
    SemVersion LauncherVersion,
    UpdateChannel Channel = UpdateChannel.Stable,
    ClientManagementMode ManagementMode = ClientManagementMode.ManagedFilesOnly,
    int MaximumManifestBytes = 2 * 1024 * 1024);

public sealed class ClientUpdateService : IClientUpdateService, IDisposable
{
    private static readonly string[] ProtectedPatterns =
    [
        "saves/**", "screenshots/**", "resourcepacks/**", "shaderpacks/**", "logs/**", "servers.dat", "options.txt",
    ];

    private readonly HttpClient _httpClient;
    private readonly IDownloadManager _downloads;
    private readonly IHashService _hashService;
    private readonly IManifestSignatureVerifier _signatureVerifier;
    private readonly ClientUpdateServiceOptions _options;
    private readonly UpdateTransactionManager _transactions;
    private readonly ILogger<ClientUpdateService> _logger;
    private readonly SemaphoreSlim _operationGate = new(1, 1);

    public ClientUpdateService(
        HttpClient httpClient,
        IDownloadManager downloads,
        IHashService hashService,
        IManifestSignatureVerifier signatureVerifier,
        ClientUpdateServiceOptions options,
        ILogger<ClientUpdateService> logger,
        ILogger<UpdateTransactionManager> transactionLogger)
    {
        _httpClient = httpClient;
        _downloads = downloads;
        _hashService = hashService;
        _signatureVerifier = signatureVerifier;
        _options = options;
        _logger = logger;
        _transactions = new UpdateTransactionManager(options.ClientRoot, hashService, transactionLogger);
    }

    public async Task<ClientUpdateCheckResult> CheckAsync(CancellationToken cancellationToken)
    {
        await EnterOperationAsync(cancellationToken).ConfigureAwait(false);
        try { return await CheckCoreAsync(cancellationToken).ConfigureAwait(false); }
        finally { _operationGate.Release(); }
    }

    public async Task<ClientUpdateResult> DownloadAndApplyAsync(IProgress<UpdateProgress> progress, CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(progress);
        await EnterOperationAsync(cancellationToken).ConfigureAwait(false);
        var correlationId = Guid.NewGuid().ToString("N");
        using var scope = _logger.BeginScope(new Dictionary<string, object> { ["CorrelationId"] = correlationId });
        try
        {
            var check = await CheckCoreAsync(cancellationToken).ConfigureAwait(false);
            var manifest = check.Manifest;
            var removed = manifest.RemovedFiles.ToList();
            if (_options.ManagementMode == ClientManagementMode.StrictModpack)
                removed.AddRange(FindStrictModeExtras(manifest));

            EnsureDiskSpace(check.RequiredDownloads, removed);
            var staging = Path.Combine(_options.ClientRoot, ".myclient-update", "staging", correlationId);
            Directory.CreateDirectory(staging);
            await DownloadFilesAsync(manifest, check.RequiredDownloads, staging, progress, cancellationToken).ConfigureAwait(false);
            await _transactions.RecordDownloadedAsync(manifest.Version, staging, cancellationToken).ConfigureAwait(false);
            await _transactions.ApplyAsync(manifest, staging, check.RequiredDownloads, removed, progress, cancellationToken).ConfigureAwait(false);
            return new ClientUpdateResult(true, manifest.Version, check.RequiredDownloads.Count, removed.Count, false);
        }
        catch (LauncherException exception)
        {
            _logger.LogError(exception, "Client update failed with {ErrorCode}", exception.ErrorCode);
            throw;
        }
        finally
        {
            _operationGate.Release();
        }
    }

    public async Task<RepairResult> RepairAsync(IProgress<UpdateProgress> progress, CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(progress);
        await EnterOperationAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var (manifest, _) = await LoadVerifiedManifestAsync(cancellationToken).ConfigureAwait(false);
            var damaged = await FindRequiredDownloadsAsync(manifest, progress, cancellationToken).ConfigureAwait(false);
            if (damaged.Count == 0) return new RepairResult(true, manifest.Files.Count, 0, 0, []);
            EnsureDiskSpace(damaged, []);
            var staging = Path.Combine(_options.ClientRoot, ".myclient-update", "staging", Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(staging);
            await DownloadFilesAsync(manifest, damaged, staging, progress, cancellationToken).ConfigureAwait(false);
            await _transactions.RecordDownloadedAsync(manifest.Version, staging, cancellationToken).ConfigureAwait(false);
            await _transactions.ApplyAsync(manifest, staging, damaged, [], progress, cancellationToken).ConfigureAwait(false);
            return new RepairResult(true, manifest.Files.Count, damaged.Count, 0, []);
        }
        catch (Exception exception) when (exception is not OperationCanceledException)
        {
            _logger.LogError(exception, "Repair failed");
            return new RepairResult(false, 0, 0, 0, [exception.Message]);
        }
        finally
        {
            _operationGate.Release();
        }
    }

    public async Task RecoverInterruptedUpdateAsync(CancellationToken cancellationToken)
        => await _transactions.RecoverAsync(cancellationToken).ConfigureAwait(false);

    private async Task<ClientUpdateCheckResult> CheckCoreAsync(CancellationToken cancellationToken)
    {
        var (manifest, _) = await LoadVerifiedManifestAsync(cancellationToken).ConfigureAwait(false);
        var required = await FindRequiredDownloadsAsync(manifest, progress: null, cancellationToken).ConfigureAwait(false);
        var installedVersion = await ReadInstalledVersionAsync(cancellationToken).ConfigureAwait(false);
        var versionUpdate = installedVersion is null || !SemVersion.TryParse(installedVersion, out var current) ||
            (SemVersion.TryParse(manifest.Version, out var candidate) && VersionPolicy.IsUpdateAvailable(current, candidate, _options.Channel));
        return new ClientUpdateCheckResult(
            versionUpdate || required.Count > 0,
            installedVersion,
            manifest,
            required,
            required.Sum(file => file.Size));
    }

    private async Task<(ClientManifest Manifest, byte[] Bytes)> LoadVerifiedManifestAsync(CancellationToken cancellationToken)
    {
        ValidateRemoteUri(_options.ManifestUri);
        ValidateRemoteUri(_options.SignatureUri);
        var manifestTask = DownloadLimitedAsync(_options.ManifestUri, _options.MaximumManifestBytes, cancellationToken);
        var signatureTask = DownloadLimitedAsync(_options.SignatureUri, 32 * 1024, cancellationToken);
        await Task.WhenAll(manifestTask, signatureTask).ConfigureAwait(false);
        var manifestBytes = await manifestTask.ConfigureAwait(false);
        var signatureBytes = await signatureTask.ConfigureAwait(false);
        if (signatureBytes.Length == 0 || !_signatureVerifier.Verify(manifestBytes, signatureBytes))
            throw new LauncherException("MANIFEST-SIGNATURE", "Подпись манифеста недействительна. Обновление остановлено.");

        ClientManifest manifest;
        try
        {
            manifest = JsonSerializer.Deserialize<ClientManifest>(manifestBytes, JsonDefaults.Strict)
                ?? throw new JsonException("Manifest is empty.");
        }
        catch (JsonException exception)
        {
            throw new LauncherException("MANIFEST-JSON", "Манифест обновления повреждён.", exception);
        }

        var validation = ManifestValidator.Validate(manifest, _options.LauncherVersion,
#if DEBUG
            allowLocalHttp: true
#else
            allowLocalHttp: false
#endif
        );
        if (!validation.IsValid)
            throw new LauncherException("MANIFEST-INVALID", "Манифест отклонён: " + string.Join("; ", validation.Errors));
        if (_options.Channel == UpdateChannel.Stable && string.Equals(manifest.Channel, "beta", StringComparison.OrdinalIgnoreCase))
            throw new LauncherException("MANIFEST-CHANNEL", "Beta-манифест не разрешён в стабильном канале.");
        return (manifest, manifestBytes);
    }

    private async Task<List<ManifestFile>> FindRequiredDownloadsAsync(
        ClientManifest manifest,
        IProgress<UpdateProgress>? progress,
        CancellationToken cancellationToken)
    {
        var paths = new SecurePathResolver(_options.ClientRoot);
        var required = new List<ManifestFile>();
        for (var index = 0; index < manifest.Files.Count; index++)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var file = manifest.Files[index];
            var localPath = paths.ResolveFile(file.Path);
            var correct = File.Exists(localPath) && new FileInfo(localPath).Length == file.Size;
            if (correct)
            {
                var hash = await _hashService.ComputeFileSha256Async(localPath, cancellationToken).ConfigureAwait(false);
                correct = string.Equals(hash, file.Sha256, StringComparison.Ordinal);
            }

            if (!correct) required.Add(file);
            progress?.Report(new UpdateProgress(
                LauncherState.CheckingClientFiles,
                $"Проверка {file.Path}",
                (index + 1d) * 100 / Math.Max(1, manifest.Files.Count),
                0,
                CurrentFile: file.Path));
        }

        return required;
    }

    private async Task DownloadFilesAsync(
        ClientManifest manifest,
        IReadOnlyList<ManifestFile> files,
        string staging,
        IProgress<UpdateProgress> progress,
        CancellationToken cancellationToken)
    {
        var stagingPaths = new SecurePathResolver(staging);
        var baseUri = new Uri(manifest.BaseUrl.EndsWith('/') ? manifest.BaseUrl : manifest.BaseUrl + '/', UriKind.Absolute);
        var tasks = files.Select(async file =>
        {
            var source = Uri.TryCreate(file.Url, UriKind.Absolute, out var absolute) ? absolute : new Uri(baseUri, file.Url);
            var destination = stagingPaths.ResolveFile(file.Path);
            await _downloads.DownloadAsync(new DownloadRequest(source, destination, file.Size, file.Sha256), progress, cancellationToken).ConfigureAwait(false);
        });
        await Task.WhenAll(tasks).ConfigureAwait(false);
    }

    private List<string> FindStrictModeExtras(ClientManifest manifest)
    {
        var expected = manifest.Files.Select(file => file.Path.Replace('\\', '/')).ToHashSet(StringComparer.OrdinalIgnoreCase);
        var preserved = ProtectedPatterns.Concat(manifest.PreservedPaths).ToArray();
        var extras = new List<string>();
        var paths = new SecurePathResolver(_options.ClientRoot);
        foreach (var managedDirectory in manifest.ManagedDirectories)
        {
            var directory = paths.ResolveFile(managedDirectory);
            if (!Directory.Exists(directory)) continue;
            foreach (var file in Directory.EnumerateFiles(directory, "*", SearchOption.AllDirectories))
            {
                var relative = Path.GetRelativePath(_options.ClientRoot, file).Replace('\\', '/');
                if (!expected.Contains(relative) && !preserved.Any(pattern => ManifestValidator.GlobMatches(pattern, relative)))
                    extras.Add(relative);
            }
        }

        return extras;
    }

    private void EnsureDiskSpace(IReadOnlyList<ManifestFile> downloads, IReadOnlyList<string> removals)
    {
        Directory.CreateDirectory(_options.ClientRoot);
        var paths = new SecurePathResolver(_options.ClientRoot);
        var backupBytes = downloads.Sum(file =>
        {
            var path = paths.ResolveFile(file.Path);
            return File.Exists(path) ? new FileInfo(path).Length : 0;
        });
        backupBytes += removals.Sum(relative =>
        {
            var path = paths.ResolveFile(relative);
            return File.Exists(path) ? new FileInfo(path).Length : 0;
        });
        var payloadBytes = downloads.Sum(file => file.Size);
        var required = payloadBytes + backupBytes + Math.Max(64L * 1024 * 1024, (payloadBytes + backupBytes) / 5);
        var root = Path.GetPathRoot(Path.GetFullPath(_options.ClientRoot))
            ?? throw new LauncherException("DISK-UNKNOWN", "Не удалось определить диск каталога клиента.");
        var drive = new DriveInfo(root);
        if (drive.AvailableFreeSpace < required)
            throw new LauncherException("DISK-FULL", $"Недостаточно места на диске {drive.Name}: требуется {required:N0} байт, доступно {drive.AvailableFreeSpace:N0} байт.");
    }

    private async Task<string?> ReadInstalledVersionAsync(CancellationToken cancellationToken)
    {
        var path = Path.Combine(_options.ClientRoot, ".myclient", "installed-version");
        return File.Exists(path) ? (await File.ReadAllTextAsync(path, cancellationToken).ConfigureAwait(false)).Trim() : null;
    }

    private async Task<byte[]> DownloadLimitedAsync(Uri uri, int maximumBytes, CancellationToken cancellationToken)
    {
        using var response = await _httpClient.GetAsync(uri, HttpCompletionOption.ResponseHeadersRead, cancellationToken).ConfigureAwait(false);
        response.EnsureSuccessStatusCode();
        if (response.Content.Headers.ContentLength is > 0 and var contentLength && contentLength > maximumBytes)
            throw new LauncherException("HTTP-TOO-LARGE", "Ответ сервера обновлений превышает допустимый размер.");
        await using var input = await response.Content.ReadAsStreamAsync(cancellationToken).ConfigureAwait(false);
        await using var output = new MemoryStream();
        var buffer = new byte[16 * 1024];
        while (true)
        {
            var read = await input.ReadAsync(buffer, cancellationToken).ConfigureAwait(false);
            if (read == 0) break;
            if (output.Length + read > maximumBytes) throw new LauncherException("HTTP-TOO-LARGE", "Ответ сервера обновлений превышает допустимый размер.");
            await output.WriteAsync(buffer.AsMemory(0, read), cancellationToken).ConfigureAwait(false);
        }

        return output.ToArray();
    }

    private async Task EnterOperationAsync(CancellationToken cancellationToken)
    {
        if (!await _operationGate.WaitAsync(TimeSpan.Zero, cancellationToken).ConfigureAwait(false))
            throw new LauncherException("UPDATE-BUSY", "Другая операция обновления уже выполняется.");
    }

    private static void ValidateRemoteUri(Uri uri)
    {
        if (uri.Scheme == Uri.UriSchemeHttps) return;
#if DEBUG
        if (uri.Scheme == Uri.UriSchemeHttp && uri.IsLoopback) return;
#endif
        throw new LauncherException("HTTP-INSECURE", "Сервис обновлений должен использовать HTTPS.");
    }

    public void Dispose() => _operationGate.Dispose();
}
