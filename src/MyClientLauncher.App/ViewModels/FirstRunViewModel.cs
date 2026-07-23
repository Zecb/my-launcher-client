using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace MyClientLauncher.App.ViewModels;

public partial class FirstRunViewModel : ObservableObject
{
    public static IReadOnlyList<string> Steps { get; } =
    [
        "Папка клиента", "Java", "Microsoft-аккаунт", "Канал обновлений",
        "Проверка соединения", "Установка клиента", "Проверка файлов", "Готово",
    ];

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(CurrentStepTitle))]
    [NotifyCanExecuteChangedFor(nameof(PreviousCommand))]
    [NotifyCanExecuteChangedFor(nameof(NextCommand))]
    private int _stepIndex;

    public string CurrentStepTitle => Steps[StepIndex];

    [RelayCommand(CanExecute = nameof(CanGoPrevious))]
    private void Previous() => StepIndex--;

    [RelayCommand(CanExecute = nameof(CanGoNext))]
    private void Next() => StepIndex++;

    private bool CanGoPrevious() => StepIndex > 0;
    private bool CanGoNext() => StepIndex < Steps.Count - 1;
}
