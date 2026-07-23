using System.Text.Json;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed class AtomicJsonSettingsStore : ISettingsStore, IDisposable
{
    private readonly string _settingsPath;
    private readonly ILogger<AtomicJsonSettingsStore> _logger;
    private readonly SemaphoreSlim _gate = new(1, 1);

    public AtomicJsonSettingsStore(ILogger<AtomicJsonSettingsStore> logger, string? settingsDirectory = null)
    {
        _logger = logger;
        var directory = settingsDirectory ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MyClientLauncher");
        _settingsPath = Path.Combine(directory, "settings.json");
    }

    public async Task<LauncherSettings> LoadAsync(CancellationToken cancellationToken)
    {
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (!File.Exists(_settingsPath)) return new LauncherSettings();
            try
            {
                await using var stream = File.OpenRead(_settingsPath);
                return await JsonSerializer.DeserializeAsync<LauncherSettings>(stream, JsonDefaults.Strict, cancellationToken).ConfigureAwait(false)
                    ?? new LauncherSettings();
            }
            catch (Exception exception) when (exception is JsonException or IOException or UnauthorizedAccessException)
            {
                _logger.LogWarning(exception, "Settings file is damaged; safe defaults will be used");
                PreserveDamagedFile();
                return await TryLoadBackupAsync(cancellationToken).ConfigureAwait(false) ?? new LauncherSettings();
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    public async Task SaveAsync(LauncherSettings settings, CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(settings);
        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var directory = Path.GetDirectoryName(_settingsPath)!;
            Directory.CreateDirectory(directory);
            var temporary = _settingsPath + ".tmp";
            var backup = _settingsPath + ".bak";
            await using (var stream = new FileStream(
                temporary, FileMode.Create, FileAccess.Write, FileShare.None, 64 * 1024,
                FileOptions.Asynchronous | FileOptions.WriteThrough))
            {
                await JsonSerializer.SerializeAsync(stream, settings, JsonDefaults.Strict, cancellationToken).ConfigureAwait(false);
                await stream.FlushAsync(cancellationToken).ConfigureAwait(false);
                stream.Flush(flushToDisk: true);
            }

            if (File.Exists(_settingsPath)) File.Copy(_settingsPath, backup, overwrite: true);
            File.Move(temporary, _settingsPath, overwrite: true);
        }
        finally
        {
            _gate.Release();
        }
    }

    private async Task<LauncherSettings?> TryLoadBackupAsync(CancellationToken cancellationToken)
    {
        var backup = _settingsPath + ".bak";
        if (!File.Exists(backup)) return null;
        try
        {
            await using var stream = File.OpenRead(backup);
            return await JsonSerializer.DeserializeAsync<LauncherSettings>(stream, JsonDefaults.Strict, cancellationToken).ConfigureAwait(false);
        }
        catch (Exception exception) when (exception is JsonException or IOException)
        {
            _logger.LogWarning(exception, "Settings backup is also damaged");
            return null;
        }
    }

    private void PreserveDamagedFile()
    {
        try
        {
            var destination = $"{_settingsPath}.corrupt-{DateTime.UtcNow:yyyyMMddHHmmss}";
            File.Move(_settingsPath, destination, overwrite: false);
        }
        catch (IOException exception)
        {
            _logger.LogWarning(exception, "Could not preserve damaged settings file");
        }
    }

    public void Dispose() => _gate.Dispose();
}
