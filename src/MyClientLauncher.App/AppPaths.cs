namespace MyClientLauncher.App;

public sealed class AppPaths
{
    public AppPaths()
    {
        LocalRoot = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "MyClientLauncher");
        RoamingRoot = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MyClientLauncher");
        Cache = Path.Combine(LocalRoot, "cache");
        Logs = Path.Combine(LocalRoot, "logs");
        Temporary = Path.Combine(LocalRoot, "temp");
        Backups = Path.Combine(LocalRoot, "backups");
        Accounts = Path.Combine(LocalRoot, "accounts");
        Settings = RoamingRoot;
        foreach (var path in new[] { LocalRoot, RoamingRoot, Cache, Logs, Temporary, Backups, Accounts }) Directory.CreateDirectory(path);
    }

    public string LocalRoot { get; }
    public string RoamingRoot { get; }
    public string Cache { get; }
    public string Logs { get; }
    public string Temporary { get; }
    public string Backups { get; }
    public string Accounts { get; }
    public string Settings { get; }
}
