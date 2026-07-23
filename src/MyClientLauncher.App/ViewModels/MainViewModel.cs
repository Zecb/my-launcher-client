using System.Collections.ObjectModel;
using System.Reflection;
using System.Runtime.InteropServices;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;
using MyClientLauncher.Minecraft;

namespace MyClientLauncher.App.ViewModels;

public sealed partial class MainViewModel : ObservableObject, IDisposable
{
    private readonly IClientUpdateService _clientUpdates;
    private readonly ILauncherUpdateService _launcherUpdates;
    private readonly IAuthenticationService _authentication;
    private readonly IMinecraftService _minecraft;
    private readonly IJavaDiscoveryService _javaDiscovery;
    private readonly INewsService _news;
    private readonly IUserInteractionService _interaction;
    private readonly AppPaths _paths;
    private readonly MinecraftOptions _minecraftOptions;
    private readonly ProductOptions _productOptions;
    private readonly UpdateServiceOptions _updateOptions;
    private readonly ConfigurationValidationResult _configurationValidation;
    private readonly ILogger<MainViewModel> _logger;
    private readonly SemaphoreSlim _operationGate = new(1, 1);
    private CancellationTokenSource? _operationCancellation;
    private LauncherUpdateInfo? _availableLauncherUpdate;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsBusy))]
    [NotifyPropertyChangedFor(nameof(IsCriticalOperation))]
    [NotifyCanExecuteChangedFor(nameof(PlayCommand))]
    [NotifyCanExecuteChangedFor(nameof(UpdateClientCommand))]
    [NotifyCanExecuteChangedFor(nameof(RepairCommand))]
    [NotifyCanExecuteChangedFor(nameof(CancelCommand))]
    private LauncherState _state = LauncherState.Idle;

    [ObservableProperty] private double _overallProgress;
    [ObservableProperty] private double _currentFileProgress;
    [ObservableProperty] private string _statusMessage = "Инициализация";
    [ObservableProperty] private string _informationMessage = string.Empty;
    [ObservableProperty] private string _downloadSpeed = "0 Б/с";
    [ObservableProperty] private string _remainingSize = "—";
    [ObservableProperty] private string _currentFile = "—";
    [ObservableProperty] private string _clientVersion = "не установлен";
    [ObservableProperty] private AuthenticatedAccount? _currentAccount;
    [ObservableProperty] private int _selectedPageIndex;
    [ObservableProperty] private bool _needsInitialSetup;
    [ObservableProperty] private string _missingConfiguration = string.Empty;
    [ObservableProperty] private string _launcherUpdateVersion = "актуальная";

    public MainViewModel(
        IClientUpdateService clientUpdates,
        ILauncherUpdateService launcherUpdates,
        IAuthenticationService authentication,
        IMinecraftService minecraft,
        IJavaDiscoveryService javaDiscovery,
        INewsService news,
        IUserInteractionService interaction,
        AppPaths paths,
        MinecraftOptions minecraftOptions,
        ProductOptions productOptions,
        UpdateServiceOptions updateOptions,
        ConfigurationValidationResult configurationValidation,
        SettingsViewModel settings,
        ILogger<MainViewModel> logger)
    {
        _clientUpdates = clientUpdates;
        _launcherUpdates = launcherUpdates;
        _authentication = authentication;
        _minecraft = minecraft;
        _javaDiscovery = javaDiscovery;
        _news = news;
        _interaction = interaction;
        _paths = paths;
        _minecraftOptions = minecraftOptions;
        _productOptions = productOptions;
        _updateOptions = updateOptions;
        _configurationValidation = configurationValidation;
        _logger = logger;
        Settings = settings;
        FirstRun = new FirstRunViewModel();
        NeedsInitialSetup = !configurationValidation.IsConfigured || !settings.FirstRunCompleted;
        MissingConfiguration = configurationValidation.IsConfigured
            ? "Завершите мастер первой настройки."
            : "Заполните: " + string.Join(", ", configurationValidation.MissingSettings);
    }

    public SettingsViewModel Settings { get; }
    public FirstRunViewModel FirstRun { get; }
    public ObservableCollection<NewsItem> NewsItems { get; } = [];
    public ObservableCollection<AuthenticatedAccount> Accounts { get; } = [];
    public ObservableCollection<string> GameLog { get; } = [];
    public string ProductName => _productOptions.Name;
    public string LauncherVersion { get; } = Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "1.0.0";
    public string MinecraftVersion => _minecraftOptions.Version;
    public string OperatingSystem { get; } = RuntimeInformation.OSDescription;
    public string ProcessArchitecture { get; } = RuntimeInformation.ProcessArchitecture.ToString();
    public string FrameworkVersion { get; } = RuntimeInformation.FrameworkDescription;
    public string SafeUpdateUrl => _updateOptions.LauncherUpdateUrl;
    public long AvailableRamMb { get; } = GC.GetGCMemoryInfo().TotalAvailableMemoryBytes / (1024 * 1024);
    public string AvailableDiskSpace => GetAvailableDiskSpace();
    public bool IsBusy => State is not (LauncherState.Idle or LauncherState.ReadyToPlay or LauncherState.Error or LauncherState.LauncherRestartRequired);
    public bool IsCriticalOperation => State is LauncherState.ApplyingClientUpdate or LauncherState.RollingBack;
    public bool IsLoggedIn => CurrentAccount is not null;
    public string UserName => CurrentAccount?.UserName ?? "Гость";

    public async Task InitializeAsync()
    {
        try
        {
            if (!NeedsInitialSetup) await _clientUpdates.RecoverInterruptedUpdateAsync(CancellationToken.None).ConfigureAwait(true);
            var news = await _news.GetAsync(CancellationToken.None).ConfigureAwait(true);
            await DispatchAsync(() =>
            {
                NewsItems.Clear();
                foreach (var item in news.Items.OrderByDescending(item => item.PublishedAtUtc)) NewsItems.Add(item);
            }).ConfigureAwait(true);
            CurrentAccount = await _authentication.TryRestoreAsync(CancellationToken.None).ConfigureAwait(true);
            await RefreshAccountsAsync(CancellationToken.None).ConfigureAwait(true);
            ClientVersion = await ReadClientVersionAsync().ConfigureAwait(true);
            if (!NeedsInitialSetup) await CheckLauncherUpdateCoreAsync(CancellationToken.None).ConfigureAwait(true);
            State = LauncherState.ReadyToPlay;
            StatusMessage = NeedsInitialSetup ? "Требуется первоначальная настройка" : "Готов к запуску";
        }
        catch (Exception exception)
        {
            HandleError(exception, preserveReadyState: NeedsInitialSetup);
        }
    }

    public void RequestCancellation() => _operationCancellation?.Cancel();

    [RelayCommand]
    private void Navigate(string? page)
    {
        SelectedPageIndex = page switch
        {
            "Home" => 0,
            "Settings" => 1,
            "Accounts" => 2,
            "Logs" => 3,
            "Diagnostics" => 4,
            "About" => 5,
            _ => 0,
        };
    }

    [RelayCommand]
    private async Task SignInAsync(CancellationToken cancellationToken)
    {
        await RunOperationAsync(LauncherState.Authenticating, "Открываем безопасный вход Microsoft...", async token =>
        {
            CurrentAccount = await _authentication.SignInAsync(token).ConfigureAwait(true);
            await RefreshAccountsAsync(token).ConfigureAwait(true);
            StatusMessage = $"Выполнен вход: {CurrentAccount.UserName}";
        }, cancellationToken).ConfigureAwait(true);
    }

    [RelayCommand]
    private async Task SignOutAsync(CancellationToken cancellationToken)
    {
        await _authentication.SignOutAsync(cancellationToken).ConfigureAwait(true);
        CurrentAccount = null;
        await RefreshAccountsAsync(cancellationToken).ConfigureAwait(true);
        StatusMessage = "Выполнен выход из аккаунта";
        NotifyAccountChanged();
    }

    [RelayCommand]
    private async Task SwitchAccountAsync(AuthenticatedAccount? account, CancellationToken cancellationToken)
    {
        if (account is null) return;
        CurrentAccount = await _authentication.SwitchAsync(account.AccountId, cancellationToken).ConfigureAwait(true);
        StatusMessage = $"Активный аккаунт: {CurrentAccount.UserName}";
        NotifyAccountChanged();
    }

    [RelayCommand]
    private async Task RemoveAccountAsync(AuthenticatedAccount? account, CancellationToken cancellationToken)
    {
        if (account is null || !_interaction.Confirm("Удаление аккаунта", $"Удалить сохранённую сессию {account.UserName}?")) return;
        await _authentication.RemoveAsync(account.AccountId, cancellationToken).ConfigureAwait(true);
        if (CurrentAccount?.AccountId == account.AccountId) CurrentAccount = null;
        await RefreshAccountsAsync(cancellationToken).ConfigureAwait(true);
        NotifyAccountChanged();
    }

    [RelayCommand(CanExecute = nameof(CanUpdate))]
    private async Task UpdateClientAsync(CancellationToken cancellationToken)
    {
        await RunOperationAsync(LauncherState.CheckingClientFiles, "Проверка файлов клиента...", async token =>
        {
            var result = await _clientUpdates.DownloadAndApplyAsync(CreateProgress(), token).ConfigureAwait(true);
            ClientVersion = result.Version;
            InformationMessage = $"Обновлено файлов: {result.DownloadedFiles}; удалено: {result.RemovedFiles}.";
        }, cancellationToken).ConfigureAwait(true);
    }

    [RelayCommand(CanExecute = nameof(CanUpdate))]
    private async Task RepairAsync(CancellationToken cancellationToken)
    {
        await RunOperationAsync(LauncherState.CheckingClientFiles, "Полная проверка управляемых файлов...", async token =>
        {
            var result = await _clientUpdates.RepairAsync(CreateProgress(), token).ConfigureAwait(true);
            InformationMessage = $"Проверено: {result.Checked}; исправлено: {result.Repaired}; пропущено: {result.Skipped}; ошибок: {result.Errors.Count}.";
            if (!result.Success) throw new LauncherException("REPAIR-FAILED", "Восстановление завершилось с ошибками: " + string.Join("; ", result.Errors));
        }, cancellationToken).ConfigureAwait(true);
    }

    [RelayCommand(CanExecute = nameof(CanPlay))]
    private async Task PlayAsync(CancellationToken cancellationToken)
    {
        if (CurrentAccount is null) return;
        await RunOperationAsync(LauncherState.InstallingMinecraft, "Проверка официальных файлов Minecraft...", async token =>
        {
            var java = await ResolveJavaAsync(token).ConfigureAwait(true);
            await _minecraft.InstallAsync(_minecraftOptions.Version, Settings.ClientDirectory, CreateProgress(), token).ConfigureAwait(true);
            State = LauncherState.LaunchingMinecraft;
            var request = new MinecraftLaunchRequest(
                _minecraftOptions.Version,
                Settings.ClientDirectory,
                java.ExecutablePath,
                Settings.MinimumRamMb,
                Settings.MaximumRamMb,
                Settings.WindowWidth,
                Settings.WindowHeight,
                Settings.FullScreen,
                Settings.ToSettings().AdditionalJvmArguments,
                Settings.ToSettings().AdditionalGameArguments,
                CurrentAccount);
            State = LauncherState.GameRunning;
            await DispatchAsync(() => _interaction.ApplyLaunchWindowBehavior(Settings.CloseAfterLaunch, Settings.MinimizeAfterLaunch)).ConfigureAwait(true);
            var result = await _minecraft.LaunchAsync(request, new Progress<string>(AppendGameLog), token).ConfigureAwait(true);
            InformationMessage = result.ExitCode == 0 ? "Minecraft завершён штатно." : $"Minecraft завершился с кодом {result.ExitCode}.";
            if (result.ExitCode != 0) throw new LauncherException("GAME-EXIT", $"Minecraft завершился с ошибкой (код {result.ExitCode}).");
        }, cancellationToken).ConfigureAwait(true);
    }

    [RelayCommand]
    private async Task CheckLauncherUpdateAsync(CancellationToken cancellationToken)
    {
        await RunOperationAsync(LauncherState.CheckingLauncherUpdate, "Проверка обновления лаунчера...",
            token => CheckLauncherUpdateCoreAsync(token), cancellationToken).ConfigureAwait(true);
    }

    [RelayCommand]
    private async Task DownloadLauncherUpdateAsync(CancellationToken cancellationToken)
    {
        if (_availableLauncherUpdate is null) return;
        await RunOperationAsync(LauncherState.DownloadingLauncherUpdate, "Загрузка обновления лаунчера...", async token =>
        {
            await _launcherUpdates.DownloadAsync(_availableLauncherUpdate, CreateProgress(), token).ConfigureAwait(true);
            State = LauncherState.LauncherRestartRequired;
            StatusMessage = "Обновление загружено. Можно перезапустить сейчас или применить при следующем запуске.";
        }, cancellationToken, setReadyAtEnd: false).ConfigureAwait(true);
    }

    [RelayCommand]
    private void RestartToUpdate()
    {
        if (_minecraft.IsGameRunning)
        {
            _interaction.ShowMessage("Обновление", "Сначала закройте Minecraft.", isError: true);
            return;
        }
        _launcherUpdates.ApplyAndRestart();
    }

    [RelayCommand(CanExecute = nameof(CanCancel))]
    private void Cancel() => RequestCancellation();

    [RelayCommand]
    private void OpenLogs() => _interaction.OpenFolder(_paths.Logs);

    [RelayCommand]
    private void OpenSupport()
    {
        if (Uri.TryCreate(_productOptions.SupportUrl, UriKind.Absolute, out var uri)) _interaction.OpenExternalLink(uri);
    }

    [RelayCommand]
    private void OpenNewsLink(NewsItem? item)
    {
        if (item?.Url is not null) _interaction.OpenExternalLink(item.Url);
    }

    [RelayCommand]
    private void CopyDiagnostics()
    {
        var report = string.Join(Environment.NewLine,
        [
            $"Launcher: {LauncherVersion}",
            $"Client: {ClientVersion}",
            $"Minecraft: {MinecraftVersion}",
            $"OS: {RuntimeInformation.OSDescription}",
            $"Architecture: {RuntimeInformation.OSArchitecture}",
            $".NET: {RuntimeInformation.FrameworkDescription}",
            $"Client path: {Settings.ClientDirectory}",
            $"Java path: {Settings.JavaPath}",
            $"RAM available: {GC.GetGCMemoryInfo().TotalAvailableMemoryBytes / (1024 * 1024)} MB",
            $"Microsoft session: {(CurrentAccount is null ? "нет" : "есть (токен скрыт)")}",
        ]);
        _interaction.CopyText(report);
        InformationMessage = "Диагностический отчёт без токенов скопирован.";
    }

    [RelayCommand]
    private async Task FinishFirstRunAsync(CancellationToken cancellationToken)
    {
        if (!_configurationValidation.IsConfigured)
        {
            _interaction.ShowMessage("Первоначальная настройка", "Сначала заполните appsettings.json: " +
                string.Join(", ", _configurationValidation.MissingSettings), isError: true);
            return;
        }
        if (CurrentAccount is null)
        {
            _interaction.ShowMessage("Первоначальная настройка", "Войдите в Microsoft-аккаунт с Minecraft Java Edition.", isError: true);
            return;
        }

        await RunOperationAsync(LauncherState.CheckingClientFiles, "Проверка первоначальной настройки...", async token =>
        {
            var validationErrors = LauncherSettingsValidator.Validate(Settings.ToSettings(), AvailableRamMb);
            if (validationErrors.Count > 0)
                throw new LauncherException("SETUP-SETTINGS", string.Join(Environment.NewLine, validationErrors));
            Directory.CreateDirectory(Settings.ClientDirectory);
            var writeProbe = Path.Combine(Settings.ClientDirectory, $".write-probe-{Guid.NewGuid():N}");
            try
            {
                await File.WriteAllTextAsync(writeProbe, "probe", token).ConfigureAwait(true);
            }
            finally
            {
                if (File.Exists(writeProbe)) File.Delete(writeProbe);
            }
            var java = MinecraftLaunchPolicy.SelectCompatibleJava(
                await _javaDiscovery.FindAsync(Settings.JavaPath, 21, token).ConfigureAwait(true), 21);
            Settings.JavaPath = java.ExecutablePath;
            var update = await _clientUpdates.DownloadAndApplyAsync(CreateProgress(), token).ConfigureAwait(true);
            ClientVersion = update.Version;
            Settings.FirstRunCompleted = true;
            await Settings.SaveCommand.ExecuteAsync(null).ConfigureAwait(true);
            NeedsInitialSetup = false;
            MissingConfiguration = string.Empty;
            InformationMessage = "Первоначальная установка проверена и завершена.";
        }, cancellationToken).ConfigureAwait(true);
    }

    private async Task RunOperationAsync(
        LauncherState initialState,
        string message,
        Func<CancellationToken, Task> operation,
        CancellationToken commandCancellation,
        bool setReadyAtEnd = true)
    {
        if (!await _operationGate.WaitAsync(TimeSpan.Zero, commandCancellation).ConfigureAwait(true)) return;
        _operationCancellation = CancellationTokenSource.CreateLinkedTokenSource(commandCancellation);
        try
        {
            State = initialState;
            StatusMessage = message;
            await operation(_operationCancellation.Token).ConfigureAwait(true);
            if (setReadyAtEnd)
            {
                State = LauncherState.ReadyToPlay;
                StatusMessage = "Готов к запуску";
            }
        }
        catch (OperationCanceledException)
        {
            State = LauncherState.ReadyToPlay;
            StatusMessage = "Операция отменена";
        }
        catch (Exception exception)
        {
            HandleError(exception);
        }
        finally
        {
            _operationCancellation.Dispose();
            _operationCancellation = null;
            _operationGate.Release();
        }
    }

    private async Task CheckLauncherUpdateCoreAsync(CancellationToken cancellationToken)
    {
        _availableLauncherUpdate = await _launcherUpdates.CheckAsync(Settings.UpdateChannel, cancellationToken).ConfigureAwait(true);
        LauncherUpdateVersion = _availableLauncherUpdate?.Version ?? "актуальная";
        InformationMessage = _availableLauncherUpdate is null
            ? "Установлена актуальная версия лаунчера."
            : $"Доступен лаунчер {_availableLauncherUpdate.Version}, размер {_availableLauncherUpdate.Size:N0} байт.";
    }

    private async Task<JavaInstallation> ResolveJavaAsync(CancellationToken cancellationToken)
    {
        var installations = await _javaDiscovery.FindAsync(Settings.JavaPath, 21, cancellationToken).ConfigureAwait(true);
        return installations.FirstOrDefault(java => java.IsCompatible)
            ?? throw new LauncherException("JAVA-NOT-FOUND", "Совместимая Java 21 не найдена. Выберите javaw.exe в настройках.");
    }

    private Progress<UpdateProgress> CreateProgress() => new(ReportProgress);

    private void ReportProgress(UpdateProgress progress)
    {
        State = progress.State;
        StatusMessage = progress.Message;
        OverallProgress = Math.Clamp(progress.OverallPercent, 0, 100);
        CurrentFileProgress = Math.Clamp(progress.CurrentFilePercent, 0, 100);
        CurrentFile = progress.CurrentFile ?? "—";
        DownloadSpeed = FormatBytes(progress.BytesPerSecond) + "/с";
        RemainingSize = progress.RemainingBytes is { } remaining ? FormatBytes(remaining) : "—";
    }

    private void AppendGameLog(string line)
    {
        _ = DispatchAsync(() =>
        {
            GameLog.Add(line);
            while (GameLog.Count > 2000) GameLog.RemoveAt(0);
        });
    }

    private async Task RefreshAccountsAsync(CancellationToken cancellationToken)
    {
        var accounts = await _authentication.GetAccountsAsync(cancellationToken).ConfigureAwait(true);
        await DispatchAsync(() =>
        {
            Accounts.Clear();
            foreach (var account in accounts) Accounts.Add(account);
            NotifyAccountChanged();
        }).ConfigureAwait(true);
    }

    private async Task<string> ReadClientVersionAsync()
    {
        var path = Path.Combine(Settings.ClientDirectory, ".myclient", "installed-version");
        return File.Exists(path) ? (await File.ReadAllTextAsync(path).ConfigureAwait(true)).Trim() : "не установлен";
    }

    private void HandleError(Exception exception, bool preserveReadyState = false)
    {
        var errorId = Guid.NewGuid().ToString("N")[..8].ToUpperInvariant();
        _logger.LogError(exception, "Operation failed. ErrorId={ErrorId}", errorId);
        var message = exception is LauncherException launcherException ? launcherException.UserMessage : "Непредвиденная ошибка. Подробности записаны в журнал.";
        State = preserveReadyState ? LauncherState.Idle : LauncherState.Error;
        StatusMessage = message;
        InformationMessage = $"Код ошибки: {errorId}";
    }

    private void NotifyAccountChanged()
    {
        OnPropertyChanged(nameof(IsLoggedIn));
        OnPropertyChanged(nameof(UserName));
        PlayCommand.NotifyCanExecuteChanged();
    }

    private bool CanPlay() => State == LauncherState.ReadyToPlay && CurrentAccount?.OwnsJavaEdition == true && !_minecraft.IsGameRunning && !NeedsInitialSetup;
    private bool CanUpdate() => State is LauncherState.ReadyToPlay or LauncherState.Idle or LauncherState.Error && !NeedsInitialSetup;
    private bool CanCancel() => IsBusy && !IsCriticalOperation;

    private static string FormatBytes(double value)
    {
        string[] units = ["Б", "КБ", "МБ", "ГБ"];
        var index = 0;
        while (value >= 1024 && index < units.Length - 1) { value /= 1024; index++; }
        return $"{value:0.##} {units[index]}";
    }

    private static Task DispatchAsync(Action action)
        => System.Windows.Application.Current.Dispatcher.InvokeAsync(action).Task;

    private string GetAvailableDiskSpace()
    {
        try
        {
            var root = Path.GetPathRoot(Path.GetFullPath(Settings.ClientDirectory));
            return root is null ? "не определено" : $"{new DriveInfo(root).AvailableFreeSpace / (1024d * 1024 * 1024):0.##} ГБ ({root})";
        }
        catch (Exception exception) when (exception is IOException or UnauthorizedAccessException or ArgumentException)
        {
            _logger.LogDebug(exception, "Could not determine available disk space for diagnostics");
            return "не определено";
        }
    }

    public void Dispose()
    {
        _operationCancellation?.Dispose();
        _operationGate.Dispose();
        GC.SuppressFinalize(this);
    }
}
