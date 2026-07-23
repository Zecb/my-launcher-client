namespace MyClientLauncher.Core;

public sealed record LauncherSettings
{
    public int MinimumRamMb { get; init; } = 1024;
    public int MaximumRamMb { get; init; } = 4096;
    public int WindowWidth { get; init; } = 1280;
    public int WindowHeight { get; init; } = 720;
    public bool FullScreen { get; init; }
    public string JavaPath { get; init; } = string.Empty;
    public string ClientDirectory { get; init; } = Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "MyClientLauncher", "client");
    public IReadOnlyList<string> AdditionalJvmArguments { get; init; } = [];
    public IReadOnlyList<string> AdditionalGameArguments { get; init; } = [];
    public bool CloseAfterLaunch { get; init; }
    public bool MinimizeAfterLaunch { get; init; } = true;
    public bool ShowGameLog { get; init; } = true;
    public UpdateChannel UpdateChannel { get; init; } = UpdateChannel.Stable;
    public int ParallelDownloads { get; init; } = 4;
    public ClientManagementMode ManagementMode { get; init; } = ClientManagementMode.ManagedFilesOnly;
    public bool StrictModeWarningAccepted { get; init; }
    public string Language { get; init; } = "ru-RU";
    public bool FirstRunCompleted { get; init; }
}

public static class LauncherSettingsValidator
{
    public static IReadOnlyList<string> Validate(LauncherSettings settings, long availableMemoryMb)
    {
        var errors = new List<string>();
        if (settings.MinimumRamMb < 512) errors.Add("Минимальная RAM должна быть не меньше 512 МБ.");
        if (settings.MaximumRamMb < settings.MinimumRamMb) errors.Add("Минимальная RAM не может превышать максимальную.");
        var sensibleMaximum = Math.Max(1024, availableMemoryMb - 2048);
        if (settings.MaximumRamMb > sensibleMaximum) errors.Add($"Максимальная RAM превышает доступный безопасный предел {sensibleMaximum} МБ.");
        if (settings.WindowWidth is < 640 or > 7680) errors.Add("Ширина окна должна быть от 640 до 7680.");
        if (settings.WindowHeight is < 480 or > 4320) errors.Add("Высота окна должна быть от 480 до 4320.");
        if (settings.ParallelDownloads is < 1 or > 8) errors.Add("Параллельных загрузок должно быть от 1 до 8.");
        if (string.IsNullOrWhiteSpace(settings.ClientDirectory) || !Path.IsPathFullyQualified(settings.ClientDirectory))
            errors.Add("Папка клиента должна быть абсолютным путём.");
        if (settings.ManagementMode == ClientManagementMode.StrictModpack && !settings.StrictModeWarningAccepted)
            errors.Add("Перед включением Strict Modpack необходимо принять предупреждение.");
        return errors;
    }
}
