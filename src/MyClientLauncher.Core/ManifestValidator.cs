using System.Text.RegularExpressions;

namespace MyClientLauncher.Core;

public sealed partial class ManifestValidator
{
    private static readonly string[] AlwaysProtected =
    [
        "saves/**", "screenshots/**", "resourcepacks/**", "shaderpacks/**", "logs/**", "servers.dat", "options.txt",
    ];

    [GeneratedRegex("^[0-9a-f]{64}$", RegexOptions.CultureInvariant)]
    private static partial Regex Sha256Pattern();

    public static ManifestValidationResult Validate(
        ClientManifest manifest,
        SemVersion launcherVersion,
        bool allowLocalHttp = false)
    {
        ArgumentNullException.ThrowIfNull(manifest);
        var errors = new List<string>();

        if (manifest.SchemaVersion != 1) errors.Add($"Unknown schemaVersion: {manifest.SchemaVersion}.");
        if (string.IsNullOrWhiteSpace(manifest.ClientId)) errors.Add("clientId is required.");
        if (!SemVersion.TryParse(manifest.Version, out _)) errors.Add("version must be SemVer.");
        if (!SemVersion.TryParse(manifest.MinimumLauncherVersion, out var minimum))
        {
            errors.Add("minimumLauncherVersion must be SemVer.");
        }
        else if (!VersionPolicy.SatisfiesMinimum(launcherVersion, minimum))
        {
            errors.Add($"Launcher {launcherVersion} is older than required {minimum}.");
        }

        if (!string.Equals(manifest.Channel, "stable", StringComparison.OrdinalIgnoreCase) &&
            !string.Equals(manifest.Channel, "beta", StringComparison.OrdinalIgnoreCase))
        {
            errors.Add("channel must be stable or beta.");
        }

        if (!IsAllowedAbsoluteUrl(manifest.BaseUrl, allowLocalHttp)) errors.Add("baseUrl must use HTTPS.");
        ValidateFiles(manifest.Files, allowLocalHttp, errors);
        ValidateRemovedAndPreserved(manifest, errors);
        return new ManifestValidationResult(errors);
    }

    public static bool IsSafeRelativePath(string? path, bool allowGlob = false)
    {
        if (string.IsNullOrWhiteSpace(path) || path.Contains('\0')) return false;
        var normalized = path.Replace('\\', '/');
        if (normalized.StartsWith('/') || normalized.StartsWith("//", StringComparison.Ordinal) ||
            normalized.StartsWith("\\\\?\\", StringComparison.Ordinal) ||
            normalized.StartsWith("\\\\.\\", StringComparison.Ordinal) ||
            Path.IsPathRooted(path) || normalized.Contains(':'))
        {
            return false;
        }

        foreach (var segment in normalized.Split('/', StringSplitOptions.None))
        {
            if (segment.Length == 0 || segment is "." or "..") return false;
            if (!allowGlob && (segment.Contains('*') || segment.Contains('?'))) return false;
        }

        return true;
    }

    public static bool GlobMatches(string pattern, string path)
    {
        var escaped = Regex.Escape(pattern.Replace('\\', '/'))
            .Replace("\\*\\*", ".*", StringComparison.Ordinal)
            .Replace("\\*", "[^/]*", StringComparison.Ordinal)
            .Replace("\\?", "[^/]", StringComparison.Ordinal);
        return Regex.IsMatch(path.Replace('\\', '/'), $"^{escaped}$", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant);
    }

    private static void ValidateFiles(IReadOnlyList<ManifestFile>? files, bool allowLocalHttp, List<string> errors)
    {
        if (files is null)
        {
            errors.Add("files is required.");
            return;
        }

        var paths = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var file in files)
        {
            if (!IsSafeRelativePath(file.Path)) errors.Add($"Unsafe file path: '{file.Path}'.");
            else if (!paths.Add(Normalize(file.Path))) errors.Add($"Duplicate file path: '{file.Path}'.");
            if (file.Size < 0) errors.Add($"Negative size for '{file.Path}'.");
            if (!Sha256Pattern().IsMatch(file.Sha256 ?? string.Empty)) errors.Add($"Invalid SHA-256 for '{file.Path}'.");
            if (string.IsNullOrWhiteSpace(file.Url)) errors.Add($"URL is required for '{file.Path}'.");
            else if (Uri.TryCreate(file.Url, UriKind.Absolute, out _) && !IsAllowedAbsoluteUrl(file.Url, allowLocalHttp))
                errors.Add($"URL must use HTTPS for '{file.Path}'.");
            else if (!Uri.TryCreate(file.Url, UriKind.Absolute, out _) && !IsSafeRelativePath(file.Url))
                errors.Add($"Unsafe relative URL for '{file.Path}'.");
        }
    }

    private static void ValidateRemovedAndPreserved(ClientManifest manifest, List<string> errors)
    {
        var removed = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var path in manifest.RemovedFiles ?? [])
        {
            if (!IsSafeRelativePath(path)) errors.Add($"Unsafe removedFiles path: '{path}'.");
            else if (!removed.Add(Normalize(path))) errors.Add($"Duplicate removedFiles path: '{path}'.");
        }

        var preserved = new List<string>(AlwaysProtected);
        foreach (var path in manifest.PreservedPaths ?? [])
        {
            if (!IsSafeRelativePath(path, allowGlob: true)) errors.Add($"Unsafe preservedPaths value: '{path}'.");
            else preserved.Add(Normalize(path));
        }

        foreach (var path in removed)
        {
            if (preserved.Any(pattern => GlobMatches(pattern, path)))
                errors.Add($"removedFiles intersects a protected path: '{path}'.");
        }

        foreach (var directory in manifest.ManagedDirectories ?? [])
        {
            if (!IsSafeRelativePath(directory)) errors.Add($"Unsafe managed directory: '{directory}'.");
        }
    }

    private static bool IsAllowedAbsoluteUrl(string? value, bool allowLocalHttp)
    {
        if (!Uri.TryCreate(value, UriKind.Absolute, out var uri)) return false;
        if (uri.Scheme == Uri.UriSchemeHttps) return true;
        return allowLocalHttp && uri.Scheme == Uri.UriSchemeHttp && uri.IsLoopback;
    }

    private static string Normalize(string value) => value.Replace('\\', '/').Trim('/');
}
