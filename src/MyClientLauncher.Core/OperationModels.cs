namespace MyClientLauncher.Core;

public sealed record UpdateProgress(
    LauncherState State,
    string Message,
    double OverallPercent = 0,
    double CurrentFilePercent = 0,
    long BytesDownloaded = 0,
    long? TotalBytes = null,
    double BytesPerSecond = 0,
    string? CurrentFile = null)
{
    public long? RemainingBytes => TotalBytes is null ? null : Math.Max(0, TotalBytes.Value - BytesDownloaded);
}

public sealed record ClientUpdateCheckResult(
    bool UpdateAvailable,
    string? InstalledVersion,
    ClientManifest Manifest,
    IReadOnlyList<ManifestFile> RequiredDownloads,
    long DownloadBytes);

public sealed record ClientUpdateResult(
    bool Success,
    string Version,
    int DownloadedFiles,
    int RemovedFiles,
    bool RolledBack,
    string? ErrorId = null);

public sealed record RepairResult(
    bool Success,
    int Checked,
    int Repaired,
    int Skipped,
    IReadOnlyList<string> Errors);

public sealed record DownloadRequest(Uri Source, string DestinationPath, long? ExpectedSize = null, string? ExpectedSha256 = null);

public sealed record DownloadResult(long BytesWritten, bool Resumed, int Attempts);

public sealed record LauncherUpdateInfo(string Version, long Size, bool IsPrerelease);

public sealed record JavaInstallation(string ExecutablePath, int MajorVersion, string Architecture, string Vendor, bool IsCompatible);

public sealed record AuthenticatedAccount(string AccountId, string UserName, string MinecraftUuid, Uri? AvatarUri, bool OwnsJavaEdition);

public sealed record MinecraftLaunchRequest(
    string Version,
    string ClientDirectory,
    string? JavaPath,
    int MinimumRamMb,
    int MaximumRamMb,
    int Width,
    int Height,
    bool FullScreen,
    IReadOnlyList<string> AdditionalJvmArguments,
    IReadOnlyList<string> AdditionalGameArguments,
    AuthenticatedAccount Account);

public sealed record MinecraftProcessResult(int ExitCode, DateTimeOffset StartedAtUtc, DateTimeOffset ExitedAtUtc);

public sealed record NewsDocument(int SchemaVersion, IReadOnlyList<NewsItem> Items);

public sealed record NewsItem(string Id, string Title, DateTimeOffset PublishedAtUtc, string Body, Uri? Url);
