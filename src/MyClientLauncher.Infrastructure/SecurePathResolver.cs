using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed class SecurePathResolver
{
    private readonly string _root;
    private readonly string _rootPrefix;

    public SecurePathResolver(string root)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(root);
        _root = Path.TrimEndingDirectorySeparator(Path.GetFullPath(root));
        _rootPrefix = _root + Path.DirectorySeparatorChar;
    }

    public string Root => _root;

    public string ResolveFile(string relativePath)
    {
        if (!ManifestValidator.IsSafeRelativePath(relativePath))
            throw new LauncherException("PATH-UNSAFE", $"Манифест содержит небезопасный путь: {relativePath}");

        var combined = Path.GetFullPath(Path.Combine(_root, relativePath.Replace('/', Path.DirectorySeparatorChar)));
        if (!combined.StartsWith(_rootPrefix, StringComparison.OrdinalIgnoreCase))
            throw new LauncherException("PATH-ESCAPE", "Попытка записи за пределами каталога клиента заблокирована.");

        EnsureNoReparsePoints(combined);
        return combined;
    }

    public static bool IsProtected(string relativePath, IEnumerable<string> preservedPatterns)
    {
        var normalized = relativePath.Replace('\\', '/');
        return preservedPatterns.Any(pattern => ManifestValidator.GlobMatches(pattern, normalized));
    }

    private void EnsureNoReparsePoints(string target)
    {
        var current = _root;
        var relative = Path.GetRelativePath(_root, target);
        foreach (var segment in relative.Split(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar))
        {
            current = Path.Combine(current, segment);
            if (!File.Exists(current) && !Directory.Exists(current)) continue;
            if ((File.GetAttributes(current) & FileAttributes.ReparsePoint) != 0)
                throw new LauncherException("PATH-LINK", $"Символическая ссылка в пути обновления запрещена: {segment}");
        }
    }
}
