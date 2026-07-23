using System.Diagnostics;

namespace VurstLauncher;

public sealed class ClientLauncher
{
    private const string DefaultGradlePath = @"C:\Gradle\gradle-8.14.3\bin\gradle.bat";
    private readonly string _projectDirectory;
    private readonly string _gradlePath;
    private readonly string _javaHome;

    private ClientLauncher(string projectDirectory, string gradlePath, string javaHome)
    {
        _projectDirectory = projectDirectory;
        _gradlePath = gradlePath;
        _javaHome = javaHome;
    }

    public static (ClientLauncher? Launcher, string? Error) Create()
    {
        var projectDirectory = ProjectLocator.FindProjectDirectory();
        if (projectDirectory is null)
            return (null, "Не удалось найти папку клиента. Поместите VurstLauncher.exe рядом с build.gradle.");

        if (!Directory.Exists(Path.Combine(projectDirectory, "build", "classes", "java", "main")))
            return (null, "Клиент ещё не собран. Сначала запустите build_client.bat.");

        var gradlePath = File.Exists(DefaultGradlePath) ? DefaultGradlePath : FindOnPath("gradle.bat");
        if (gradlePath is null)
            return (null, "Gradle 8.14.3 не найден. Ожидаемый путь: C:\\Gradle\\gradle-8.14.3\\bin\\gradle.bat");

        var javaHome = FindJava21Home(projectDirectory);
        if (javaHome is null)
            return (null, "Java 21 не найдена. Запустите run_main.bat один раз, чтобы она установилась автоматически.");

        return (new ClientLauncher(projectDirectory, gradlePath, javaHome), null);
    }

    public Process Start(int memoryMb, int instanceNumber)
    {
        var runDirectory = instanceNumber == 1
            ? "run"
            : $"run/launcher/instance-{instanceNumber:00}";

        var instanceDirectory = Path.Combine(
            _projectDirectory,
            runDirectory.Replace('/', Path.DirectorySeparatorChar));

        Directory.CreateDirectory(instanceDirectory);
        if (instanceNumber > 1)
            SyncClientConfigs(instanceDirectory);

        var command = string.Join(" ", new[]
        {
            QuoteForCmd(_gradlePath),
            "runClient",
            "--console=plain",
            "--no-daemon",
            "-x compileJava",
            "-x processResources",
            "-x classes",
            $"-PlauncherMemoryMb={memoryMb}",
            $"-PlauncherRunDir={runDirectory}"
        });

        var startInfo = new ProcessStartInfo
        {
            FileName = Environment.GetEnvironmentVariable("ComSpec") ?? "cmd.exe",
            WorkingDirectory = _projectDirectory,
            UseShellExecute = false,
            CreateNoWindow = true,
            WindowStyle = ProcessWindowStyle.Hidden,
            Arguments = $"/d /s /c \"{command}\""
        };

        startInfo.Environment["JAVA_HOME"] = _javaHome;
        startInfo.Environment["PATH"] = Path.Combine(_javaHome, "bin") + Path.PathSeparator +
                                        (Environment.GetEnvironmentVariable("PATH") ?? string.Empty);

        var process = Process.Start(startInfo)
                      ?? throw new InvalidOperationException("Windows не смогла создать процесс клиента.");
        process.EnableRaisingEvents = true;
        return process;
    }

    private void SyncClientConfigs(string instanceDirectory)
    {
        var sourceDirectory = Path.Combine(_projectDirectory, "run", ".vurstvisual", "configs");
        if (!Directory.Exists(sourceDirectory))
            return;

        var targetDirectory = Path.Combine(instanceDirectory, ".vurstvisual", "configs");
        foreach (var sourceFile in Directory.EnumerateFiles(sourceDirectory, "*", SearchOption.AllDirectories))
        {
            var relativePath = Path.GetRelativePath(sourceDirectory, sourceFile);
            var targetFile = Path.Combine(targetDirectory, relativePath);
            Directory.CreateDirectory(Path.GetDirectoryName(targetFile)!);
            File.Copy(sourceFile, targetFile, overwrite: true);
        }
    }

    private static string QuoteForCmd(string value) => $"\"{value.Replace("\"", "\"\"")}\"";

    private static string? FindJava21Home(string projectDirectory)
    {
        var candidates = new List<string>();

        candidates.Add(Path.Combine(projectDirectory, ".java", "jdk-21"));

        var environmentHome = Environment.GetEnvironmentVariable("JAVA_HOME");
        if (!string.IsNullOrWhiteSpace(environmentHome))
            candidates.Add(environmentHome);

        foreach (var root in new[]
                 {
                     Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Java"),
                     Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Eclipse Adoptium"),
                     Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Microsoft")
                 })
        {
            if (!Directory.Exists(root))
                continue;

            candidates.AddRange(Directory.EnumerateDirectories(root, "*21*", SearchOption.TopDirectoryOnly)
                .OrderByDescending(path => path));
        }

        return candidates.FirstOrDefault(IsJava21Home);
    }

    private static bool IsJava21Home(string home)
    {
        var java = Path.Combine(home, "bin", "java.exe");
        if (!File.Exists(java))
            return false;

        try
        {
            using var process = Process.Start(new ProcessStartInfo
            {
                FileName = java,
                Arguments = "-version",
                UseShellExecute = false,
                RedirectStandardError = true,
                RedirectStandardOutput = true,
                CreateNoWindow = true
            });

            if (process is null)
                return false;

            var output = process.StandardError.ReadToEnd() + process.StandardOutput.ReadToEnd();
            process.WaitForExit(3000);
            return process.ExitCode == 0 &&
                   (output.Contains("version \"21", StringComparison.OrdinalIgnoreCase) ||
                    output.Contains("openjdk 21", StringComparison.OrdinalIgnoreCase));
        }
        catch
        {
            return false;
        }
    }

    private static string? FindOnPath(string executable)
    {
        var path = Environment.GetEnvironmentVariable("PATH");
        if (string.IsNullOrWhiteSpace(path))
            return null;

        return path.Split(Path.PathSeparator, StringSplitOptions.RemoveEmptyEntries)
            .Select(folder => Path.Combine(folder.Trim('"'), executable))
            .FirstOrDefault(File.Exists);
    }
}
