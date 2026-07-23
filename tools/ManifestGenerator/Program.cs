using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using MyClientLauncher.Core;

return await ManifestGeneratorProgram.RunAsync(args, CancellationToken.None).ConfigureAwait(false);

internal static class ManifestGeneratorProgram
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        WriteIndented = true,
        PropertyNamingPolicy = null,
    };

    public static async Task<int> RunAsync(string[] args, CancellationToken cancellationToken)
    {
        try
        {
            var options = GeneratorOptions.Parse(args);
            var manifest = await BuildManifestAsync(options, cancellationToken).ConfigureAwait(false);
            Directory.CreateDirectory(options.OutputDirectory);
            var manifestBytes = JsonSerializer.SerializeToUtf8Bytes(manifest, JsonOptions);
            var privateKeyPem = await LoadPrivateKeyAsync(options, cancellationToken).ConfigureAwait(false);
            byte[] signature;
            using (var rsa = RSA.Create())
            {
                rsa.ImportFromPem(privateKeyPem);
                signature = rsa.SignData(manifestBytes, HashAlgorithmName.SHA256, RSASignaturePadding.Pss);
            }

            await File.WriteAllBytesAsync(Path.Combine(options.OutputDirectory, "manifest.json"), manifestBytes, cancellationToken).ConfigureAwait(false);
            await File.WriteAllTextAsync(
                Path.Combine(options.OutputDirectory, "manifest.sig"),
                Convert.ToBase64String(signature),
                new UTF8Encoding(encoderShouldEmitUTF8Identifier: false),
                cancellationToken).ConfigureAwait(false);
            CryptographicOperations.ZeroMemory(signature);
            Console.WriteLine($"Manifest {manifest.Version}: {manifest.Files.Count} files, {manifest.RemovedFiles.Count} removed.");
            return 0;
        }
        catch (Exception exception)
        {
            Console.Error.WriteLine($"Manifest generation failed: {exception.Message}");
            return 1;
        }
    }

    private static async Task<ClientManifest> BuildManifestAsync(GeneratorOptions options, CancellationToken cancellationToken)
    {
        var inputRoot = Path.GetFullPath(options.InputDirectory);
        var files = new List<ManifestFile>();
        foreach (var file in Directory.EnumerateFiles(inputRoot, "*", SearchOption.AllDirectories).Order(StringComparer.Ordinal))
        {
            cancellationToken.ThrowIfCancellationRequested();
            var relative = Path.GetRelativePath(inputRoot, file).Replace('\\', '/');
            if (!ManifestValidator.IsSafeRelativePath(relative)) throw new InvalidDataException($"Unsafe path: {relative}");
            await using var stream = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.Read, 128 * 1024, FileOptions.Asynchronous | FileOptions.SequentialScan);
            var hash = Convert.ToHexStringLower(await SHA256.HashDataAsync(stream, cancellationToken).ConfigureAwait(false));
            var assetUrl = relative;
            if (string.Equals(options.UrlMode, "github", StringComparison.Ordinal))
            {
                assetUrl = CreateGitHubAssetName(relative);
                var assetOutput = options.AssetsOutputDirectory
                    ?? throw new InvalidOperationException("--assets-output is required when --url-mode github is used.");
                Directory.CreateDirectory(assetOutput);
                File.Copy(file, Path.Combine(assetOutput, assetUrl), overwrite: true);
            }
            files.Add(new ManifestFile
            {
                Path = relative,
                Url = assetUrl,
                Size = stream.Length,
                Sha256 = hash,
                Required = true,
                Executable = string.Equals(Path.GetExtension(file), ".exe", StringComparison.OrdinalIgnoreCase),
            });
        }

        var removed = await FindRemovedFilesAsync(options.PreviousManifestPath, files, cancellationToken).ConfigureAwait(false);
        return new ClientManifest
        {
            SchemaVersion = 1,
            ClientId = options.ClientId,
            Version = SemVersion.Parse(options.Version).ToString(),
            Channel = options.Channel,
            PublishedAtUtc = DateTimeOffset.UtcNow,
            MinimumLauncherVersion = SemVersion.Parse(options.MinimumLauncherVersion).ToString(),
            MinecraftVersion = options.MinecraftVersion,
            Loader = new LoaderDescriptor { Type = options.LoaderType, Version = options.LoaderVersion },
            BaseUrl = options.BaseUrl,
            Files = files,
            RemovedFiles = removed,
            PreservedPaths = ["saves/**", "screenshots/**", "resourcepacks/**", "shaderpacks/**", "servers.dat", "options.txt", "logs/**"],
            ManagedDirectories = ["mods", "config/myclient", ".myclient-resources"],
        };
    }

    private static async Task<IReadOnlyList<string>> FindRemovedFilesAsync(
        string? previousManifestPath,
        IReadOnlyList<ManifestFile> current,
        CancellationToken cancellationToken)
    {
        if (string.IsNullOrWhiteSpace(previousManifestPath) || !File.Exists(previousManifestPath)) return [];
        await using var stream = File.OpenRead(previousManifestPath);
        var previous = await JsonSerializer.DeserializeAsync<ClientManifest>(stream, cancellationToken: cancellationToken).ConfigureAwait(false)
            ?? throw new InvalidDataException("Previous manifest is empty.");
        var paths = current.Select(file => file.Path).ToHashSet(StringComparer.OrdinalIgnoreCase);
        return previous.Files.Select(file => file.Path).Where(path => !paths.Contains(path)).Order(StringComparer.Ordinal).ToArray();
    }

    private static async Task<string> LoadPrivateKeyAsync(GeneratorOptions options, CancellationToken cancellationToken)
    {
        if (!string.IsNullOrWhiteSpace(options.PrivateKeyPath))
            return await File.ReadAllTextAsync(options.PrivateKeyPath, cancellationToken).ConfigureAwait(false);
        var value = Environment.GetEnvironmentVariable(options.PrivateKeyEnvironmentVariable);
        if (string.IsNullOrWhiteSpace(value))
            throw new InvalidOperationException($"Private key is missing. Use --private-key or environment variable {options.PrivateKeyEnvironmentVariable}.");
        return File.Exists(value) ? await File.ReadAllTextAsync(value, cancellationToken).ConfigureAwait(false) : value;
    }

    private static string CreateGitHubAssetName(string relativePath)
    {
        var pathHash = Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(relativePath)))[..16];
        var extension = Path.GetExtension(relativePath);
        return $"client-{pathHash}{extension}";
    }
}

internal sealed record GeneratorOptions(
    string InputDirectory,
    string OutputDirectory,
    string ClientId,
    string Version,
    string Channel,
    string MinimumLauncherVersion,
    string MinecraftVersion,
    string LoaderType,
    string LoaderVersion,
    string BaseUrl,
    string? PreviousManifestPath,
    string? PrivateKeyPath,
    string PrivateKeyEnvironmentVariable,
    string UrlMode,
    string? AssetsOutputDirectory)
{
    public static GeneratorOptions Parse(string[] args)
    {
        var values = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        for (var index = 0; index < args.Length; index += 2)
        {
            if (!args[index].StartsWith("--", StringComparison.Ordinal) || index + 1 >= args.Length)
                throw new ArgumentException("Arguments must be --name value pairs.");
            values[args[index][2..]] = args[index + 1];
        }

        string Required(string name) => values.TryGetValue(name, out var value) && !string.IsNullOrWhiteSpace(value)
            ? value
            : throw new ArgumentException($"Missing --{name}.");
        var input = Path.GetFullPath(Required("input"));
        if (!Directory.Exists(input)) throw new DirectoryNotFoundException(input);
        var channel = values.GetValueOrDefault("channel", "stable").ToLowerInvariant();
        if (channel is not ("stable" or "beta")) throw new ArgumentException("Channel must be stable or beta.");
        var baseUrl = Required("base-url");
        if (!Uri.TryCreate(baseUrl, UriKind.Absolute, out var baseUri) || baseUri.Scheme != Uri.UriSchemeHttps)
            throw new ArgumentException("--base-url must be an absolute HTTPS URL.");
        var urlMode = values.GetValueOrDefault("url-mode", "relative").ToLowerInvariant();
        if (urlMode is not ("relative" or "github")) throw new ArgumentException("--url-mode must be relative or github.");
        var assetsOutput = values.GetValueOrDefault("assets-output");
        if (urlMode == "github" && string.IsNullOrWhiteSpace(assetsOutput))
            throw new ArgumentException("--assets-output is required for GitHub release assets.");
        return new GeneratorOptions(
            input,
            Path.GetFullPath(values.GetValueOrDefault("output", Directory.GetCurrentDirectory())),
            values.GetValueOrDefault("client-id", "my-client"),
            Required("version"),
            channel,
            Required("minimum-launcher-version"),
            Required("minecraft-version"),
            Required("loader-type"),
            Required("loader-version"),
            baseUrl,
            values.GetValueOrDefault("previous-manifest"),
            values.GetValueOrDefault("private-key"),
            values.GetValueOrDefault("private-key-env", "CLIENT_MANIFEST_PRIVATE_KEY"),
            urlMode,
            string.IsNullOrWhiteSpace(assetsOutput) ? null : Path.GetFullPath(assetsOutput));
    }
}
