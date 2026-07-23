using System.Text.Json.Serialization;

namespace MyClientLauncher.Core;

public sealed record ClientManifest
{
    [JsonPropertyName("schemaVersion")]
    public int SchemaVersion { get; init; } = 1;

    [JsonPropertyName("clientId")]
    public required string ClientId { get; init; }

    [JsonPropertyName("version")]
    public required string Version { get; init; }

    [JsonPropertyName("channel")]
    public required string Channel { get; init; }

    [JsonPropertyName("publishedAtUtc")]
    public DateTimeOffset PublishedAtUtc { get; init; }

    [JsonPropertyName("minimumLauncherVersion")]
    public required string MinimumLauncherVersion { get; init; }

    [JsonPropertyName("minecraftVersion")]
    public required string MinecraftVersion { get; init; }

    [JsonPropertyName("loader")]
    public required LoaderDescriptor Loader { get; init; }

    [JsonPropertyName("baseUrl")]
    public required string BaseUrl { get; init; }

    [JsonPropertyName("files")]
    public required IReadOnlyList<ManifestFile> Files { get; init; }

    [JsonPropertyName("removedFiles")]
    public IReadOnlyList<string> RemovedFiles { get; init; } = [];

    [JsonPropertyName("preservedPaths")]
    public IReadOnlyList<string> PreservedPaths { get; init; } = [];

    [JsonPropertyName("managedDirectories")]
    public IReadOnlyList<string> ManagedDirectories { get; init; } = [];
}

public sealed record LoaderDescriptor
{
    [JsonPropertyName("type")]
    public required string Type { get; init; }

    [JsonPropertyName("version")]
    public required string Version { get; init; }
}

public sealed record ManifestFile
{
    [JsonPropertyName("path")]
    public required string Path { get; init; }

    [JsonPropertyName("url")]
    public required string Url { get; init; }

    [JsonPropertyName("size")]
    public long Size { get; init; }

    [JsonPropertyName("sha256")]
    public required string Sha256 { get; init; }

    [JsonPropertyName("executable")]
    public bool Executable { get; init; }

    [JsonPropertyName("required")]
    public bool Required { get; init; } = true;
}

public sealed record ManifestValidationResult(IReadOnlyList<string> Errors)
{
    public bool IsValid => Errors.Count == 0;
}
