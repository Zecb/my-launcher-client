using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;
using Velopack;
using Velopack.Sources;

namespace MyClientLauncher.Updater;

public sealed class VelopackLauncherUpdateService : ILauncherUpdateService, IDisposable
{
    private readonly string _updateUrl;
    private readonly ILogger<VelopackLauncherUpdateService> _logger;
    private readonly SemaphoreSlim _gate = new(1, 1);
    private UpdateManager? _manager;
    private UpdateInfo? _pending;

    public VelopackLauncherUpdateService(string updateUrl, ILogger<VelopackLauncherUpdateService> logger)
    {
        _updateUrl = updateUrl;
        _logger = logger;
    }

    public async Task<LauncherUpdateInfo?> CheckAsync(UpdateChannel channel, CancellationToken cancellationToken)
    {
        ValidateConfiguration();
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var updateSource = CreateUpdateSource(channel);
            _manager = new UpdateManager(updateSource, new UpdateOptions
            {
                AllowVersionDowngrade = false,
                ExplicitChannel = channel == UpdateChannel.Beta ? "beta" : "stable",
                MaximumDeltasBeforeFallback = 10,
            });
            if (!_manager.IsInstalled)
            {
                _logger.LogInformation("Velopack update check skipped for unpackaged/portable development build");
                return null;
            }

            _pending = await _manager.CheckForUpdatesAsync().WaitAsync(cancellationToken).ConfigureAwait(false);
            if (_pending is null) return null;
            var asset = _pending.TargetFullRelease;
            return new LauncherUpdateInfo(asset.Version.ToString(), asset.Size, asset.Version.IsPrerelease);
        }
        catch (Exception exception) when (exception is not OperationCanceledException)
        {
            _logger.LogError(exception, "Velopack update check failed");
            throw new LauncherException("LAUNCHER-UPDATE-CHECK", "Не удалось проверить обновление лаунчера.", exception);
        }
        finally
        {
            _gate.Release();
        }
    }

    public async Task DownloadAsync(
        LauncherUpdateInfo update,
        IProgress<UpdateProgress> progress,
        CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(update);
        ArgumentNullException.ThrowIfNull(progress);
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (_manager is null || _pending is null || !string.Equals(_pending.TargetFullRelease.Version.ToString(), update.Version, StringComparison.Ordinal))
                throw new LauncherException("LAUNCHER-UPDATE-STATE", "Сначала выполните повторную проверку обновления лаунчера.");
            await _manager.DownloadUpdatesAsync(_pending, percentage => progress.Report(new UpdateProgress(
                LauncherState.DownloadingLauncherUpdate,
                $"Загрузка лаунчера {update.Version}",
                percentage,
                percentage,
                TotalBytes: update.Size)), cancellationToken).ConfigureAwait(false);
        }
        catch (LauncherException)
        {
            throw;
        }
        catch (Exception exception) when (exception is not OperationCanceledException)
        {
            _logger.LogError(exception, "Velopack update download failed");
            throw new LauncherException("LAUNCHER-UPDATE-DOWNLOAD", "Не удалось скачать обновление лаунчера.", exception);
        }
        finally
        {
            _gate.Release();
        }
    }

    public void ApplyAndRestart()
    {
        if (_manager is null || _pending is null)
            throw new LauncherException("LAUNCHER-UPDATE-STATE", "Нет загруженного обновления для применения.");
        _manager.ApplyUpdatesAndRestart(_pending);
    }

    private void ValidateConfiguration()
    {
        if (string.IsNullOrWhiteSpace(_updateUrl) || _updateUrl.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase))
            throw new LauncherException("CFG-LAUNCHER-UPDATE", "Не настроен адрес обновлений лаунчера.");
        if (!Uri.TryCreate(_updateUrl, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps)
        {
#if DEBUG
            if (!(uri is { Scheme: "http", IsLoopback: true }))
#endif
                throw new LauncherException("CFG-LAUNCHER-UPDATE", "Адрес обновлений лаунчера должен использовать HTTPS.");
        }
    }

    private IUpdateSource CreateUpdateSource(UpdateChannel channel)
    {
        var uri = new Uri(_updateUrl, UriKind.Absolute);
        return string.Equals(uri.Host, "github.com", StringComparison.OrdinalIgnoreCase)
            ? new GithubSource(_updateUrl, accessToken: null, channel == UpdateChannel.Beta)
            : new SimpleWebSource(_updateUrl);
    }

    public void Dispose() => _gate.Dispose();
}
