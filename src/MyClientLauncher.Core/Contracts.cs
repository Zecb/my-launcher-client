namespace MyClientLauncher.Core;

public interface IClientUpdateService
{
    Task<ClientUpdateCheckResult> CheckAsync(CancellationToken cancellationToken);
    Task<ClientUpdateResult> DownloadAndApplyAsync(IProgress<UpdateProgress> progress, CancellationToken cancellationToken);
    Task<RepairResult> RepairAsync(IProgress<UpdateProgress> progress, CancellationToken cancellationToken);
    Task RecoverInterruptedUpdateAsync(CancellationToken cancellationToken);
}

public interface IDownloadManager
{
    Task<DownloadResult> DownloadAsync(DownloadRequest request, IProgress<UpdateProgress>? progress, CancellationToken cancellationToken);
    Task CleanupStalePartsAsync(string rootDirectory, TimeSpan maximumAge, CancellationToken cancellationToken);
}

public interface IHashService
{
    Task<string> ComputeFileSha256Async(string path, CancellationToken cancellationToken);
    string ComputeSha256(ReadOnlySpan<byte> data);
}

public interface IManifestSignatureVerifier
{
    bool Verify(ReadOnlySpan<byte> manifestBytes, ReadOnlySpan<byte> signatureBytes);
}

public interface ISettingsStore
{
    Task<LauncherSettings> LoadAsync(CancellationToken cancellationToken);
    Task SaveAsync(LauncherSettings settings, CancellationToken cancellationToken);
}

public interface ITokenVault
{
    Task StoreAsync(string accountId, ReadOnlyMemory<byte> value, CancellationToken cancellationToken);
    Task<byte[]?> RetrieveAsync(string accountId, CancellationToken cancellationToken);
    Task RemoveAsync(string accountId, CancellationToken cancellationToken);
}

public interface IAuthenticationService
{
    Task<AuthenticatedAccount> SignInAsync(CancellationToken cancellationToken);
    Task<AuthenticatedAccount?> TryRestoreAsync(CancellationToken cancellationToken);
    Task<IReadOnlyList<AuthenticatedAccount>> GetAccountsAsync(CancellationToken cancellationToken);
    Task<AuthenticatedAccount> SwitchAsync(string accountId, CancellationToken cancellationToken);
    Task SignOutAsync(CancellationToken cancellationToken);
    Task RemoveAsync(string accountId, CancellationToken cancellationToken);
}

public interface IMinecraftService
{
    bool IsGameRunning { get; }
    Task InstallAsync(string version, string clientDirectory, IProgress<UpdateProgress> progress, CancellationToken cancellationToken);
    Task<MinecraftProcessResult> LaunchAsync(MinecraftLaunchRequest request, IProgress<string> log, CancellationToken cancellationToken);
}

public interface IJavaDiscoveryService
{
    Task<IReadOnlyList<JavaInstallation>> FindAsync(string? preferredPath, int requiredMajorVersion, CancellationToken cancellationToken);
}

public interface ILauncherUpdateService
{
    Task<LauncherUpdateInfo?> CheckAsync(UpdateChannel channel, CancellationToken cancellationToken);
    Task DownloadAsync(LauncherUpdateInfo update, IProgress<UpdateProgress> progress, CancellationToken cancellationToken);
    void ApplyAndRestart();
}

public interface INewsService
{
    Task<NewsDocument> GetAsync(CancellationToken cancellationToken);
}
