using System.Diagnostics;
using System.Text.RegularExpressions;
using MyClientLauncher.Core;

namespace MyClientLauncher.Minecraft;

public sealed partial class JavaDiscoveryService : IJavaDiscoveryService
{
    [GeneratedRegex("(?:version \\\"|openjdk\\s+)(?:1\\.)?(\\d+)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex VersionPattern();

    [GeneratedRegex("os\\.arch\\s*=\\s*([^\\r\\n]+)", RegexOptions.IgnoreCase | RegexOptions.CultureInvariant)]
    private static partial Regex ArchitecturePattern();

    public async Task<IReadOnlyList<JavaInstallation>> FindAsync(
        string? preferredPath,
        int requiredMajorVersion,
        CancellationToken cancellationToken)
    {
        var candidates = EnumerateCandidates(preferredPath).Distinct(StringComparer.OrdinalIgnoreCase);
        var installations = new List<JavaInstallation>();
        foreach (var candidate in candidates)
        {
            cancellationToken.ThrowIfCancellationRequested();
            if (!File.Exists(candidate)) continue;
            var installation = await InspectAsync(candidate, requiredMajorVersion, cancellationToken).ConfigureAwait(false);
            if (installation is not null) installations.Add(installation);
        }

        return installations
            .OrderByDescending(java => java.IsCompatible)
            .ThenByDescending(java => java.MajorVersion)
            .ToArray();
    }

    private static IEnumerable<string> EnumerateCandidates(string? preferredPath)
    {
        if (!string.IsNullOrWhiteSpace(preferredPath)) yield return NormalizeExecutable(preferredPath);
        var path = Environment.GetEnvironmentVariable("PATH");
        if (!string.IsNullOrWhiteSpace(path))
        {
            foreach (var directory in path.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries))
            {
                yield return Path.Combine(directory.Trim('"'), "javaw.exe");
                yield return Path.Combine(directory.Trim('"'), "java.exe");
            }
        }

        foreach (var environmentName in new[] { "JAVA_HOME", "JDK_HOME" })
        {
            var home = Environment.GetEnvironmentVariable(environmentName);
            if (!string.IsNullOrWhiteSpace(home)) yield return Path.Combine(home, "bin", "javaw.exe");
        }

        foreach (var root in GetKnownRoots())
        {
            if (!Directory.Exists(root)) continue;
            foreach (var executable in Directory.EnumerateFiles(root, "javaw.exe", SearchOption.AllDirectories).Take(40))
                yield return executable;
        }
    }

    private static IEnumerable<string> GetKnownRoots()
    {
        var programFiles = Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles);
        yield return Path.Combine(programFiles, "Java");
        yield return Path.Combine(programFiles, "Eclipse Adoptium");
        yield return Path.Combine(programFiles, "Microsoft");
        yield return Path.Combine(programFiles, "Amazon Corretto");
        yield return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), ".minecraft", "runtime");
    }

    private static async Task<JavaInstallation?> InspectAsync(string executable, int requiredMajorVersion, CancellationToken cancellationToken)
    {
        using var timeout = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeout.CancelAfter(TimeSpan.FromSeconds(5));
        try
        {
            var inspectionExecutable = Path.Combine(Path.GetDirectoryName(executable)!, "java.exe");
            if (!File.Exists(inspectionExecutable)) inspectionExecutable = executable;
            using var process = Process.Start(new ProcessStartInfo
            {
                FileName = inspectionExecutable,
                Arguments = "-XshowSettings:properties -version",
                UseShellExecute = false,
                RedirectStandardError = true,
                RedirectStandardOutput = true,
                CreateNoWindow = true,
            });
            if (process is null) return null;
            var outputTask = process.StandardOutput.ReadToEndAsync(timeout.Token);
            var errorTask = process.StandardError.ReadToEndAsync(timeout.Token);
            await process.WaitForExitAsync(timeout.Token).ConfigureAwait(false);
            var output = await outputTask.ConfigureAwait(false) + await errorTask.ConfigureAwait(false);
            var versionMatch = VersionPattern().Match(output);
            if (!versionMatch.Success || !int.TryParse(versionMatch.Groups[1].Value, out var major)) return null;
            var architecture = ArchitecturePattern().Match(output) is { Success: true } architectureMatch
                ? architectureMatch.Groups[1].Value.Trim()
                : "unknown";
            var vendorLine = output.Split('\n').FirstOrDefault(line => line.Contains("java.vendor", StringComparison.OrdinalIgnoreCase));
            var vendor = vendorLine?.Split('=', 2).Last().Trim() ?? "unknown";
            return new JavaInstallation(executable, major, architecture, vendor, major == requiredMajorVersion);
        }
        catch (Exception exception) when (exception is IOException or InvalidOperationException or OperationCanceledException)
        {
            return null;
        }
    }

    private static string NormalizeExecutable(string value)
    {
        var full = Path.GetFullPath(value);
        return Directory.Exists(full) ? Path.Combine(full, "bin", "javaw.exe") : full;
    }
}
