using System.ComponentModel;
using System.Windows;
using MyClientLauncher.App.ViewModels;
using MyClientLauncher.Core;

namespace MyClientLauncher.App;

public partial class MainWindow : Window
{
    private readonly IUserInteractionService _interaction;

    public MainWindow(MainViewModel viewModel, IUserInteractionService interaction)
    {
        ViewModel = viewModel;
        _interaction = interaction;
        DataContext = viewModel;
        InitializeComponent();
    }

    public MainViewModel ViewModel { get; }

    protected override void OnClosing(CancelEventArgs e)
    {
        if (ViewModel.IsCriticalOperation)
        {
            e.Cancel = true;
            _interaction.ShowMessage("Обновление", "Применение обновления — не закрывайте приложение.");
            return;
        }

        if (ViewModel.State == LauncherState.GameRunning && !ViewModel.Settings.CloseAfterLaunch &&
            !_interaction.Confirm("Minecraft запущен", "Закрытие лаунчера остановит игровой процесс. Продолжить?"))
        {
            e.Cancel = true;
            return;
        }

        if (!(ViewModel.State == LauncherState.GameRunning && ViewModel.Settings.CloseAfterLaunch))
            ViewModel.RequestCancellation();
        base.OnClosing(e);
    }
}
