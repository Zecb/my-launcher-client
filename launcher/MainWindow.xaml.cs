using System.Diagnostics;
using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;

namespace VurstLauncher;

public partial class MainWindow : Window
{
    private static readonly Brush ReadyBrush = new SolidColorBrush(Color.FromRgb(110, 231, 183));
    private static readonly Brush BusyBrush = new SolidColorBrush(Color.FromRgb(167, 139, 250));
    private static readonly Brush ErrorBrush = new SolidColorBrush(Color.FromRgb(251, 113, 133));

    private readonly long _totalSystemMemoryMb;
    private int _instanceCount = 1;
    private int _activeClients;
    private bool _launchInProgress;

    public MainWindow()
    {
        InitializeComponent();

        _totalSystemMemoryMb = SystemMemory.GetTotalMegabytes();
        var maximumMemory = Math.Clamp((_totalSystemMemoryMb - 2048) / 512 * 512, 2048, 32768);
        MemorySlider.Maximum = maximumMemory;
        MaximumMemoryLabel.Text = FormatMemory((int)maximumMemory);

        var settings = SettingsStore.Load();
        MemorySlider.Value = Math.Clamp(settings.MemoryMb, (int)MemorySlider.Minimum, (int)MemorySlider.Maximum);
        SetInstanceCount(Math.Clamp(settings.InstanceCount, 1, 99));
        UpdateMemorySummary();
    }

    private void TitleBar_MouseLeftButtonDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ClickCount == 2)
        {
            WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
            return;
        }

        if (e.LeftButton == MouseButtonState.Pressed)
            DragMove();
    }

    private void MinimizeButton_Click(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;

    private void CloseButton_Click(object sender, RoutedEventArgs e) => Close();

    private void MemorySlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (!IsInitialized)
            return;

        UpdateMemorySummary();
    }

    private void MemoryPreset_Click(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: string raw } && int.TryParse(raw, out var memoryMb))
            MemorySlider.Value = Math.Min(memoryMb, MemorySlider.Maximum);
    }

    private void DecreaseCount_Click(object sender, RoutedEventArgs e) => SetInstanceCount(_instanceCount - 1);

    private void IncreaseCount_Click(object sender, RoutedEventArgs e) => SetInstanceCount(_instanceCount + 1);

    private void InstanceCountTextBox_PreviewTextInput(object sender, TextCompositionEventArgs e)
    {
        e.Handled = !e.Text.All(char.IsDigit);
    }

    private void InstanceCountTextBox_TextChanged(object sender, TextChangedEventArgs e)
    {
        if (!IsInitialized || !int.TryParse(InstanceCountTextBox.Text, out var value))
            return;

        _instanceCount = Math.Clamp(value, 1, 99);
        UpdateMemorySummary();
    }

    private async void LaunchButton_Click(object sender, RoutedEventArgs e)
    {
        if (_launchInProgress || _activeClients > 0)
            return;

        var memoryMb = (int)MemorySlider.Value;
        var requestedTotal = (long)memoryMb * _instanceCount;
        if (requestedTotal > _totalSystemMemoryMb * 0.85)
        {
            var answer = MessageBox.Show(
                $"Для запуска выбрано {FormatMemory(requestedTotal)}, а в системе установлено {FormatMemory(_totalSystemMemoryMb)}. " +
                "Windows и лаунчеру тоже нужна память. Всё равно продолжить?",
                "Слишком много памяти",
                MessageBoxButton.YesNo,
                MessageBoxImage.Warning);

            if (answer != MessageBoxResult.Yes)
                return;
        }

        var (launcher, validationError) = ClientLauncher.Create();
        if (launcher is null)
        {
            SetStatus("Запуск недоступен", validationError ?? "Неизвестная ошибка", ErrorBrush);
            MessageBox.Show(validationError, "Vurst Visual", MessageBoxButton.OK, MessageBoxImage.Error);
            return;
        }

        SettingsStore.Save(new LauncherSettings
        {
            MemoryMb = memoryMb,
            InstanceCount = _instanceCount
        });

        _launchInProgress = true;
        RefreshLaunchButton();
        SetStatus("Подготовка клиентов", $"Запускаем 0 из {_instanceCount}", BusyBrush);

        var started = 0;
        try
        {
            for (var instance = 1; instance <= _instanceCount; instance++)
            {
                var process = launcher.Start(memoryMb, instance);
                Interlocked.Increment(ref _activeClients);
                started++;
                var capturedInstance = instance;
                process.Exited += (_, _) => ClientProcessExited(process, capturedInstance);

                SetStatus("Клиенты запускаются", $"Запущено {started} из {_instanceCount}", BusyBrush);
                ActiveClientsLabel.Text = $"{_activeClients} АКТИВНО";

                if (instance < _instanceCount)
                    await Task.Delay(700);
            }

            SetStatus(
                _instanceCount == 1 ? "Minecraft запущен" : "Все клиенты запущены",
                $"Память: {FormatMemory(memoryMb)} на каждый клиент",
                ReadyBrush);
        }
        catch (Exception exception)
        {
            SetStatus("Ошибка запуска", exception.Message, ErrorBrush);
            MessageBox.Show(
                $"Удалось запустить: {started} из {_instanceCount}.\n\n{exception.Message}",
                "Vurst Visual",
                MessageBoxButton.OK,
                MessageBoxImage.Error);
        }
        finally
        {
            _launchInProgress = false;
            RefreshLaunchButton();
        }
    }

    private void ClientProcessExited(Process process, int instanceNumber)
    {
        var exitCode = -1;
        try
        {
            exitCode = process.ExitCode;
            process.Dispose();
        }
        catch
        {
            // The launcher may be closing while Windows releases the process handle.
        }

        var active = Math.Max(0, Interlocked.Decrement(ref _activeClients));
        Dispatcher.BeginInvoke(() =>
        {
            ActiveClientsLabel.Text = $"{active} АКТИВНО";

            if (active == 0)
            {
                SetStatus(
                    exitCode == 0 ? "Готов к запуску" : $"Клиент {instanceNumber} завершился с ошибкой",
                    exitCode == 0 ? "Все клиенты закрыты" : $"Код завершения: {exitCode}",
                    exitCode == 0 ? ReadyBrush : ErrorBrush);
            }
            else
            {
                SetStatus("Minecraft работает", $"Осталось активных клиентов: {active}", ReadyBrush);
            }

            RefreshLaunchButton();
        });
    }

    private void SetInstanceCount(int value)
    {
        _instanceCount = Math.Clamp(value, 1, 99);
        if (InstanceCountTextBox.Text != _instanceCount.ToString(CultureInfo.InvariantCulture))
            InstanceCountTextBox.Text = _instanceCount.ToString(CultureInfo.InvariantCulture);
        UpdateMemorySummary();
    }

    private void UpdateMemorySummary()
    {
        if (!IsInitialized)
            return;

        var memoryMb = (int)MemorySlider.Value;
        MemoryValueLabel.Text = FormatMemory(memoryMb);
        TotalMemoryLabel.Text = FormatMemory((long)memoryMb * _instanceCount);
        SystemMemoryLabel.Text = $"В системе {FormatMemory(_totalSystemMemoryMb)} • настройки сохраняются автоматически";
    }

    private void RefreshLaunchButton()
    {
        LaunchButton.IsEnabled = !_launchInProgress && _activeClients == 0;
        LaunchButton.Content = _launchInProgress
            ? "ЗАПУСКАЕМ..."
            : _activeClients > 0
                ? "КЛИЕНТ УЖЕ ЗАПУЩЕН"
                : "ЗАПУСТИТЬ КЛИЕНТ";
    }

    private void SetStatus(string title, string subtitle, Brush color)
    {
        StatusTitle.Text = title;
        StatusSubtitle.Text = subtitle;
        StatusDotLarge.Fill = color;
    }

    private static string FormatMemory(long memoryMb)
    {
        var gigabytes = memoryMb / 1024d;
        return Math.Abs(gigabytes - Math.Round(gigabytes)) < 0.01
            ? $"{gigabytes:0} ГБ"
            : $"{gigabytes:0.0} ГБ";
    }
}
