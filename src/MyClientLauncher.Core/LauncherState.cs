namespace MyClientLauncher.Core;

public enum LauncherState
{
    Idle,
    CheckingLauncherUpdate,
    DownloadingLauncherUpdate,
    LauncherRestartRequired,
    CheckingClientFiles,
    DownloadingClientFiles,
    VerifyingClientFiles,
    ApplyingClientUpdate,
    RollingBack,
    ReadyToPlay,
    Authenticating,
    InstallingMinecraft,
    LaunchingMinecraft,
    GameRunning,
    Error,
}

public enum UpdateChannel
{
    Stable,
    Beta,
}

public enum ClientManagementMode
{
    ManagedFilesOnly,
    StrictModpack,
}

public enum UpdateTransactionStage
{
    None,
    Downloaded,
    Verified,
    Applying,
    RollbackRequired,
    Committed,
}
