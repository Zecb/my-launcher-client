using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using MyClientLauncher.Core;

namespace MyClientLauncher.App.ViewModels;

public partial class SettingsViewModel : ObservableObject
{
    private readonly ISettingsStore _store;
    private readonly IJavaDiscoveryService _javaDiscovery;
    private readonly IUserInteractionService _interaction;

    [ObservableProperty] private int _minimumRamMb;
    [ObservableProperty] private int _maximumRamMb;
    [ObservableProperty] private int _windowWidth;
    [ObservableProperty] private int _windowHeight;
    [ObservableProperty] private bool _fullScreen;
    [ObservableProperty] private string _javaPath = string.Empty;
    [ObservableProperty] private string _clientDirectory = string.Empty;
    [ObservableProperty] private string _additionalJvmArguments = string.Empty;
    [ObservableProperty] private string _additionalGameArguments = string.Empty;
    [ObservableProperty] private bool _closeAfterLaunch;
    [ObservableProperty] private bool _minimizeAfterLaunch;
    [ObservableProperty] private bool _showGameLog;
    [ObservableProperty] private UpdateChannel _updateChannel;
    [ObservableProperty] private int _parallelDownloads;
    [ObservableProperty] private ClientManagementMode _managementMode;
    [ObservableProperty] private bool _strictModeWarningAccepted;
    [ObservableProperty] private string _language = "ru-RU";
    [ObservableProperty] private bool _firstRunCompleted;
    [ObservableProperty] private string _javaDescription = "Java ещё не проверена";
    [ObservableProperty] private string _saveStatus = string.Empty;

    public SettingsViewModel(
        LauncherSettings settings,
        ISettingsStore store,
        IJavaDiscoveryService javaDiscovery,
        IUserInteractionService interaction)
    {
        _store = store;
        _javaDiscovery = javaDiscovery;
        _interaction = interaction;
        MinimumRamMb = settings.MinimumRamMb;
        MaximumRamMb = settings.MaximumRamMb;
        WindowWidth = settings.WindowWidth;
        WindowHeight = settings.WindowHeight;
        FullScreen = settings.FullScreen;
        JavaPath = settings.JavaPath;
        ClientDirectory = settings.ClientDirectory;
        AdditionalJvmArguments = string.Join(' ', settings.AdditionalJvmArguments);
        AdditionalGameArguments = string.Join(' ', settings.AdditionalGameArguments);
        CloseAfterLaunch = settings.CloseAfterLaunch;
        MinimizeAfterLaunch = settings.MinimizeAfterLaunch;
        ShowGameLog = settings.ShowGameLog;
        UpdateChannel = settings.UpdateChannel;
        ParallelDownloads = settings.ParallelDownloads;
        ManagementMode = settings.ManagementMode;
        StrictModeWarningAccepted = settings.StrictModeWarningAccepted;
        Language = settings.Language;
        FirstRunCompleted = settings.FirstRunCompleted;
    }

    public LauncherSettings ToSettings() => new()
    {
        MinimumRamMb = MinimumRamMb,
        MaximumRamMb = MaximumRamMb,
        WindowWidth = WindowWidth,
        WindowHeight = WindowHeight,
        FullScreen = FullScreen,
        JavaPath = JavaPath,
        ClientDirectory = ClientDirectory,
        AdditionalJvmArguments = SplitArguments(AdditionalJvmArguments),
        AdditionalGameArguments = SplitArguments(AdditionalGameArguments),
        CloseAfterLaunch = CloseAfterLaunch,
        MinimizeAfterLaunch = MinimizeAfterLaunch,
        ShowGameLog = ShowGameLog,
        UpdateChannel = UpdateChannel,
        ParallelDownloads = ParallelDownloads,
        ManagementMode = ManagementMode,
        StrictModeWarningAccepted = StrictModeWarningAccepted,
        Language = Language,
        FirstRunCompleted = FirstRunCompleted,
    };

    [RelayCommand]
    private async Task SaveAsync(CancellationToken cancellationToken)
    {
        var settings = ToSettings();
        var memoryMb = GC.GetGCMemoryInfo().TotalAvailableMemoryBytes / (1024 * 1024);
        var errors = LauncherSettingsValidator.Validate(settings, memoryMb);
        if (errors.Count > 0)
        {
            SaveStatus = string.Join(Environment.NewLine, errors);
            _interaction.ShowMessage("Настройки", SaveStatus, isError: true);
            return;
        }

        await _store.SaveAsync(settings, cancellationToken).ConfigureAwait(true);
        SaveStatus = "Настройки сохранены атомарно. Для смены папки клиента перезапустите лаунчер.";
    }

    [RelayCommand]
    private async Task DiscoverJavaAsync(CancellationToken cancellationToken)
    {
        JavaDescription = "Поиск Java 21...";
        var installations = await _javaDiscovery.FindAsync(JavaPath, 21, cancellationToken).ConfigureAwait(true);
        var compatible = installations.FirstOrDefault(java => java.IsCompatible);
        if (compatible is null)
        {
            JavaDescription = "Совместимая Java 21 x64 не найдена";
            return;
        }

        JavaPath = compatible.ExecutablePath;
        JavaDescription = $"Java {compatible.MajorVersion}, {compatible.Architecture}, {compatible.Vendor}";
    }

    [RelayCommand]
    private void ChooseClientDirectory()
    {
        var selected = _interaction.SelectFolder(ClientDirectory);
        if (selected is not null) ClientDirectory = selected;
    }

    [RelayCommand]
    private void ChooseJava()
    {
        var selected = _interaction.SelectJavaExecutable(JavaPath);
        if (selected is not null) JavaPath = selected;
    }

    [RelayCommand]
    private void EnableStrictMode()
    {
        if (!_interaction.Confirm(
            "Strict Modpack",
            "Строгий режим удаляет посторонние файлы только из каталогов, явно управляемых манифестом. Сохранения и пользовательские ресурсы защищены. Включить?"))
            return;
        StrictModeWarningAccepted = true;
        ManagementMode = ClientManagementMode.StrictModpack;
    }

    private static string[] SplitArguments(string value)
        => value.Split(' ', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);
}
