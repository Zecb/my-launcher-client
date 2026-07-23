using System.Diagnostics;
using System.Windows;
using Microsoft.Win32;

namespace MyClientLauncher.App;

public interface IUserInteractionService
{
    bool Confirm(string title, string message);
    void ShowMessage(string title, string message, bool isError = false);
    void OpenFolder(string path);
    void OpenExternalLink(Uri uri);
    void CopyText(string text);
    string? SelectFolder(string? initialDirectory);
    string? SelectJavaExecutable(string? initialPath);
    void ApplyLaunchWindowBehavior(bool closeAfterLaunch, bool minimizeAfterLaunch);
}

public sealed class WpfUserInteractionService : IUserInteractionService
{
    public bool Confirm(string title, string message)
        => MessageBox.Show(message, title, MessageBoxButton.YesNo, MessageBoxImage.Question) == MessageBoxResult.Yes;

    public void ShowMessage(string title, string message, bool isError = false)
        => MessageBox.Show(message, title, MessageBoxButton.OK, isError ? MessageBoxImage.Error : MessageBoxImage.Information);

    public void OpenFolder(string path)
    {
        Directory.CreateDirectory(path);
        Process.Start(new ProcessStartInfo { FileName = path, UseShellExecute = true });
    }

    public void OpenExternalLink(Uri uri)
    {
        if (uri.Scheme != Uri.UriSchemeHttps) throw new InvalidOperationException("Only HTTPS links can be opened.");
        if (!Confirm("Внешняя ссылка", $"Открыть ссылку в браузере?\n\n{uri}")) return;
        Process.Start(new ProcessStartInfo { FileName = uri.AbsoluteUri, UseShellExecute = true });
    }

    public void CopyText(string text) => Clipboard.SetText(text);

    public string? SelectFolder(string? initialDirectory)
    {
        var dialog = new OpenFolderDialog
        {
            Title = "Выберите папку клиента",
            InitialDirectory = Directory.Exists(initialDirectory) ? initialDirectory : null,
            Multiselect = false,
        };
        return dialog.ShowDialog() == true ? dialog.FolderName : null;
    }

    public string? SelectJavaExecutable(string? initialPath)
    {
        var dialog = new OpenFileDialog
        {
            Title = "Выберите javaw.exe",
            Filter = "Java runtime (javaw.exe;java.exe)|javaw.exe;java.exe|Executable files (*.exe)|*.exe",
            FileName = File.Exists(initialPath) ? initialPath : null,
            CheckFileExists = true,
            Multiselect = false,
        };
        return dialog.ShowDialog() == true ? dialog.FileName : null;
    }

    public void ApplyLaunchWindowBehavior(bool closeAfterLaunch, bool minimizeAfterLaunch)
    {
        var window = Application.Current.MainWindow;
        if (closeAfterLaunch) window.Close();
        else if (minimizeAfterLaunch) window.WindowState = WindowState.Minimized;
    }
}
