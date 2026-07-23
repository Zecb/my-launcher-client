using System.Diagnostics;
using CmlLib.Core;
using CmlLib.Core.Installers;
using CmlLib.Core.ModLoaders.FabricMC;
using CmlLib.Core.ProcessBuilder;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;

namespace MyClientLauncher.Minecraft;

public sealed class CmlMinecraftService : IMinecraftService, IDisposable
{
    private readonly ICmlSessionAccessor _sessions;
    private readonly MinecraftOptions _options;
    private readonly HttpClient _httpClient;
    private readonly ILogger<CmlMinecraftService> _logger;
    private readonly SemaphoreSlim _processGate = new(1, 1);
    private Process? _runningProcess;

    public CmlMinecraftService(
        ICmlSessionAccessor sessions,
        MinecraftOptions options,
        HttpClient httpClient,
        ILogger<CmlMinecraftService> logger)
    {
        _sessions = sessions;
        _options = options;
        _httpClient = httpClient;
        _logger = logger;
    }

    public bool IsGameRunning => _runningProcess is { HasExited: false };

    public async Task InstallAsync(
        string version,
        string clientDirectory,
        IProgress<UpdateProgress> progress,
        CancellationToken cancellationToken)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(version);
        ArgumentNullException.ThrowIfNull(progress);
        ArgumentException.ThrowIfNullOrWhiteSpace(clientDirectory);
        var launcher = new MinecraftLauncher(new MinecraftPath(clientDirectory));
        EventHandler<InstallerProgressChangedEventArgs> fileHandler = (_, args) => progress.Report(new UpdateProgress(
            LauncherState.InstallingMinecraft,
            $"Minecraft: {args.Name}",
            args.TotalTasks <= 0 ? 0 : args.ProgressedTasks * 100d / args.TotalTasks));
        EventHandler<ByteProgress> byteHandler = (_, args) => progress.Report(new UpdateProgress(
            LauncherState.InstallingMinecraft,
            "Загрузка официальных файлов Minecraft",
            args.TotalBytes <= 0 ? 0 : args.ProgressedBytes * 100d / args.TotalBytes,
            BytesDownloaded: args.ProgressedBytes,
            TotalBytes: args.TotalBytes));
        launcher.FileProgressChanged += fileHandler;
        launcher.ByteProgressChanged += byteHandler;
        try
        {
            await launcher.InstallAsync(version, cancellationToken).AsTask().ConfigureAwait(false);
            if (string.Equals(_options.LoaderType, "Fabric", StringComparison.OrdinalIgnoreCase))
            {
                if (string.IsNullOrWhiteSpace(_options.LoaderVersion) || _options.LoaderVersion.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase))
                    throw new LauncherException("CFG-FABRIC", "Не настроена версия Fabric Loader.");
                var fabric = new FabricInstaller(_httpClient);
                await fabric.Install(version, _options.LoaderVersion, new MinecraftPath(clientDirectory)).WaitAsync(cancellationToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException)
        {
            throw;
        }
        catch (Exception exception)
        {
            throw new LauncherException("MINECRAFT-INSTALL", "Не удалось установить Minecraft из официальных источников.", exception);
        }
        finally
        {
            launcher.FileProgressChanged -= fileHandler;
            launcher.ByteProgressChanged -= byteHandler;
        }
    }

    public async Task<MinecraftProcessResult> LaunchAsync(
        MinecraftLaunchRequest request,
        IProgress<string> log,
        CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(request);
        ArgumentNullException.ThrowIfNull(log);
        MinecraftLaunchPolicy.EnsureAccountCanPlay(request.Account);
        if (!await _processGate.WaitAsync(TimeSpan.Zero, cancellationToken).ConfigureAwait(false))
            throw new LauncherException("GAME-RUNNING", "Minecraft уже запущен.");
        try
        {
            MinecraftLaunchPolicy.EnsureProcessCanStart(IsGameRunning);
            var minecraftPath = new MinecraftPath(request.ClientDirectory);
            var launcher = new MinecraftLauncher(minecraftPath);
            var versionName = string.Equals(_options.LoaderType, "Fabric", StringComparison.OrdinalIgnoreCase)
                ? FabricInstaller.GetVersionName(request.Version, _options.LoaderVersion)
                : request.Version;
            var launchOptions = new MLaunchOption
            {
                Session = _sessions.GetRequiredSession(request.Account.AccountId),
                JavaPath = request.JavaPath,
                MinimumRamMb = request.MinimumRamMb,
                MaximumRamMb = request.MaximumRamMb,
                ScreenWidth = request.Width,
                ScreenHeight = request.Height,
                FullScreen = request.FullScreen,
                GameLauncherName = "MyClient Launcher",
                GameLauncherVersion = typeof(CmlMinecraftService).Assembly.GetName().Version?.ToString() ?? "1.0.0",
                ExtraJvmArguments = request.AdditionalJvmArguments.Select(MArgument.FromCommandLine).ToArray(),
                ExtraGameArguments = request.AdditionalGameArguments.Select(MArgument.FromCommandLine).ToArray(),
            };
            var process = await launcher.BuildProcessAsync(versionName, launchOptions, cancellationToken).ConfigureAwait(false);
            _runningProcess = process;
            var wrapper = new ProcessWrapper(process);
            wrapper.OutputReceived += (_, line) => log.Report(Redact(line));
            var startedAt = DateTimeOffset.UtcNow;
            wrapper.StartWithEvents();
            if (_logger.IsEnabled(LogLevel.Information))
                _logger.LogInformation("Minecraft started with PID {ProcessId}, version {Version}", process.Id, versionName);
            using var registration = cancellationToken.Register(() =>
            {
                try { if (!process.HasExited) process.Kill(entireProcessTree: true); }
                catch (InvalidOperationException) { }
            });
            var exitCode = await wrapper.WaitForExitTaskAsync().ConfigureAwait(false);
            var exitedAt = DateTimeOffset.UtcNow;
            if (_logger.IsEnabled(LogLevel.Information))
                _logger.LogInformation("Minecraft process {ProcessId} exited with code {ExitCode}", process.Id, exitCode);
            return new MinecraftProcessResult(exitCode, startedAt, exitedAt);
        }
        catch (LauncherException)
        {
            throw;
        }
        catch (Exception exception)
        {
            throw new LauncherException("MINECRAFT-LAUNCH", "Minecraft не удалось запустить.", exception);
        }
        finally
        {
            _runningProcess?.Dispose();
            _runningProcess = null;
            _processGate.Release();
        }
    }

    private static string Redact(string value)
    {
        var sensitiveMarkers = new[] { "accessToken", "refresh_token", "authorization:" };
        return sensitiveMarkers.Any(marker => value.Contains(marker, StringComparison.OrdinalIgnoreCase))
            ? "[секретные данные удалены из игрового лога]"
            : value;
    }

    public void Dispose()
    {
        _runningProcess?.Dispose();
        _processGate.Dispose();
    }
}
