namespace VurstLauncher;

public static class ProjectLocator
{
    public static string? FindProjectDirectory()
    {
        var current = new DirectoryInfo(AppContext.BaseDirectory);

        for (var level = 0; current is not null && level < 8; level++, current = current.Parent)
        {
            if (File.Exists(Path.Combine(current.FullName, "build.gradle")) &&
                File.Exists(Path.Combine(current.FullName, "settings.gradle")))
            {
                return current.FullName;
            }
        }

        return null;
    }
}
