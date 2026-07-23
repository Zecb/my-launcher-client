using MyClientLauncher.Core;

namespace MyClientLauncher.Core.Tests;

public sealed class VersionPolicyTests
{
    [Fact]
    public void NewerVersionIsAnUpdate()
        => Assert.True(VersionPolicy.IsUpdateAvailable(SemVersion.Parse("1.2.3"), SemVersion.Parse("1.3.0"), UpdateChannel.Stable));

    [Fact]
    public void OlderVersionIsNotAnUpdate()
        => Assert.False(VersionPolicy.IsUpdateAvailable(SemVersion.Parse("2.0.0"), SemVersion.Parse("1.9.9"), UpdateChannel.Stable));

    [Fact]
    public void StableChannelRejectsPrerelease()
        => Assert.False(VersionPolicy.IsUpdateAvailable(SemVersion.Parse("1.0.0"), SemVersion.Parse("1.1.0-beta.1"), UpdateChannel.Stable));

    [Fact]
    public void BetaChannelAcceptsPrerelease()
        => Assert.True(VersionPolicy.IsUpdateAvailable(SemVersion.Parse("1.0.0"), SemVersion.Parse("1.1.0-beta.1"), UpdateChannel.Beta));

    [Fact]
    public void VersionsAreNotComparedAsStrings()
        => Assert.True(SemVersion.Parse("1.10.0") > SemVersion.Parse("1.9.0"));

    [Fact]
    public void MinimumLauncherVersionIsEnforced()
        => Assert.False(VersionPolicy.SatisfiesMinimum(SemVersion.Parse("1.4.9"), SemVersion.Parse("1.5.0")));

    [Theory]
    [InlineData("1.0.0-alpha", "1.0.0-alpha.1")]
    [InlineData("1.0.0-beta.2", "1.0.0-beta.11")]
    [InlineData("1.0.0-rc.1", "1.0.0")]
    public void SemVerPrereleaseOrderingIsCorrect(string older, string newer)
        => Assert.True(SemVersion.Parse(older) < SemVersion.Parse(newer));
}

public sealed class ManifestValidatorTests
{
    [Fact]
    public void ValidManifestIsAccepted()
        => Assert.True(ManifestValidator.Validate(CreateManifest(), SemVersion.Parse("1.0.0")).IsValid);

    [Fact]
    public void UnknownSchemaIsRejected()
        => Assert.Contains(ManifestValidator.Validate(CreateManifest() with { SchemaVersion = 2 }, SemVersion.Parse("1.0.0")).Errors,
            error => error.Contains("schemaVersion", StringComparison.Ordinal));

    [Fact]
    public void InvalidHashIsRejected()
        => AssertInvalidFile(CreateFile() with { Sha256 = "1234" }, "SHA-256");

    [Fact]
    public void DuplicatePathIsRejected()
    {
        var file = CreateFile();
        var manifest = CreateManifest() with { Files = [file, file with { Path = "MODS/MY-CLIENT.JAR" }] };
        Assert.Contains(ManifestValidator.Validate(manifest, SemVersion.Parse("1.0.0")).Errors,
            error => error.Contains("Duplicate", StringComparison.Ordinal));
    }

    [Theory]
    [InlineData("C:/Windows/win.ini")]
    [InlineData("../outside.txt")]
    [InlineData("mods/../../outside.txt")]
    [InlineData("\\\\server\\share\\file.jar")]
    [InlineData("\\\\?\\C:\\outside.txt")]
    [InlineData("\\\\.\\PhysicalDrive0")]
    public void UnsafePathsAreRejected(string path)
        => AssertInvalidFile(CreateFile() with { Path = path }, "Unsafe");

    [Fact]
    public void PreservedAndRemovedIntersectionIsRejected()
    {
        var manifest = CreateManifest() with { RemovedFiles = ["saves/world/level.dat"] };
        Assert.Contains(ManifestValidator.Validate(manifest, SemVersion.Parse("1.0.0")).Errors,
            error => error.Contains("protected", StringComparison.Ordinal));
    }

    [Fact]
    public void IncompatibleLauncherIsRejected()
    {
        var manifest = CreateManifest() with { MinimumLauncherVersion = "2.0.0" };
        Assert.Contains(ManifestValidator.Validate(manifest, SemVersion.Parse("1.9.9")).Errors,
            error => error.Contains("older", StringComparison.Ordinal));
    }

    [Fact]
    public void NegativeSizeIsRejected()
        => AssertInvalidFile(CreateFile() with { Size = -1 }, "Negative");

    [Fact]
    public void InsecureUrlIsRejected()
        => AssertInvalidFile(CreateFile() with { Url = "http://example.com/client.jar" }, "HTTPS");

    private static void AssertInvalidFile(ManifestFile file, string expectedError)
    {
        var result = ManifestValidator.Validate(CreateManifest() with { Files = [file] }, SemVersion.Parse("1.0.0"));
        Assert.Contains(result.Errors, error => error.Contains(expectedError, StringComparison.OrdinalIgnoreCase));
    }

    internal static ClientManifest CreateManifest() => new()
    {
        SchemaVersion = 1,
        ClientId = "my-client",
        Version = "1.0.0",
        Channel = "stable",
        PublishedAtUtc = DateTimeOffset.Parse("2026-07-23T10:00:00Z", System.Globalization.CultureInfo.InvariantCulture),
        MinimumLauncherVersion = "1.0.0",
        MinecraftVersion = "1.21.4",
        Loader = new LoaderDescriptor { Type = "fabric", Version = "0.16.14" },
        BaseUrl = "https://example.com/client/1.0.0/",
        Files = [CreateFile()],
        RemovedFiles = [],
        PreservedPaths = ["saves/**"],
        ManagedDirectories = ["mods"],
    };

    private static ManifestFile CreateFile() => new()
    {
        Path = "mods/my-client.jar",
        Url = "mods/my-client.jar",
        Size = 4,
        Sha256 = new string('a', 64),
        Required = true,
    };
}

public sealed class SettingsValidationTests
{
    [Fact]
    public void SafeDefaultsAreValidForTypicalMemory()
        => Assert.Empty(LauncherSettingsValidator.Validate(new LauncherSettings(), 16 * 1024));

    [Fact]
    public void InvalidRamRangeIsRejected()
    {
        var settings = new LauncherSettings { MinimumRamMb = 8192, MaximumRamMb = 4096 };
        Assert.Contains(LauncherSettingsValidator.Validate(settings, 16 * 1024),
            error => error.Contains("не может превышать", StringComparison.Ordinal));
    }

    [Fact]
    public void ExcessiveRamIsRejected()
    {
        var settings = new LauncherSettings { MaximumRamMb = 32768 };
        Assert.NotEmpty(LauncherSettingsValidator.Validate(settings, 8192));
    }

    [Fact]
    public void StrictModeRequiresAcknowledgement()
    {
        var settings = new LauncherSettings { ManagementMode = ClientManagementMode.StrictModpack };
        Assert.Contains(LauncherSettingsValidator.Validate(settings, 16 * 1024),
            error => error.Contains("Strict Modpack", StringComparison.Ordinal));
    }
}

public sealed class StartupConfigurationTests
{
    [Fact]
    public void ValidHttpsConfigurationIsAccepted()
    {
        var result = StartupConfigurationValidator.Validate(
            new ProductOptions { SupportUrl = "https://example.test/support" },
            ValidUpdates(),
            new MinecraftOptions { Version = "1.21.4", LoaderVersion = "0.16.14" },
            new AuthenticationOptions { MicrosoftClientId = "00000000-0000-0000-0000-000000000001" });
        Assert.True(result.IsConfigured);
    }

    [Fact]
    public void InvalidAndInsecureUrlsAreReported()
    {
        var updates = ValidUpdates();
        updates.ClientManifestUrl = "http://example.test/manifest.json";
        updates.NewsUrl = "not-a-url";
        var result = StartupConfigurationValidator.Validate(
            new ProductOptions { SupportUrl = "javascript:alert(1)" }, updates,
            new MinecraftOptions { Version = "1.21.4", LoaderVersion = "0.16.14" },
            new AuthenticationOptions { MicrosoftClientId = "client-id" });
        Assert.Contains(nameof(ProductOptions.SupportUrl), result.MissingSettings);
        Assert.Contains(nameof(UpdateServiceOptions.ClientManifestUrl), result.MissingSettings);
        Assert.Contains(nameof(UpdateServiceOptions.NewsUrl), result.MissingSettings);
    }

    [Fact]
    public void LoopbackHttpIsAcceptedForDevelopmentEndpoints()
    {
        var updates = ValidUpdates();
        updates.ClientManifestUrl = "http://localhost:8080/manifest.json";
        var result = StartupConfigurationValidator.Validate(
            new ProductOptions { SupportUrl = "https://example.test/support" }, updates,
            new MinecraftOptions { Version = "1.21.4", LoaderVersion = "0.16.14" },
            new AuthenticationOptions { MicrosoftClientId = "client-id" });
        Assert.DoesNotContain(nameof(UpdateServiceOptions.ClientManifestUrl), result.MissingSettings);
    }

    private static UpdateServiceOptions ValidUpdates() => new()
    {
        LauncherChannel = "stable",
        LauncherUpdateUrl = "https://github.com/GITHUB_OWNER/GITHUB_REPOSITORY",
        ClientManifestUrl = "https://example.test/manifest.json",
        ClientManifestSignatureUrl = "https://example.test/manifest.sig",
        NewsUrl = "https://example.test/news.json",
        ManifestPublicKeyPem = "-----BEGIN PUBLIC KEY-----\nconfigured\n-----END PUBLIC KEY-----",
    };
}
