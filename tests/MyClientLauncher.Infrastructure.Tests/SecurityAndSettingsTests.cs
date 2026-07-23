using System.Security.Cryptography;
using System.Text;
using Microsoft.Extensions.Logging.Abstractions;
using MyClientLauncher.Core;
using MyClientLauncher.Infrastructure;

namespace MyClientLauncher.Infrastructure.Tests;

public sealed class ManifestSignatureTests
{
    [Fact]
    public void CorrectRsaPssSignatureIsAccepted()
    {
        using var rsa = RSA.Create(2048);
        var bytes = Encoding.UTF8.GetBytes("{\"schemaVersion\":1}");
        var signature = rsa.SignData(bytes, HashAlgorithmName.SHA256, RSASignaturePadding.Pss);
        using var verifier = new RsaManifestSignatureVerifier(rsa.ExportSubjectPublicKeyInfoPem());

        Assert.True(verifier.Verify(bytes, Encoding.UTF8.GetBytes(Convert.ToBase64String(signature))));
    }

    [Fact]
    public void ChangedManifestIsRejected()
    {
        using var rsa = RSA.Create(2048);
        var original = Encoding.UTF8.GetBytes("original");
        var signature = rsa.SignData(original, HashAlgorithmName.SHA256, RSASignaturePadding.Pss);
        using var verifier = new RsaManifestSignatureVerifier(rsa.ExportSubjectPublicKeyInfoPem());

        Assert.False(verifier.Verify(Encoding.UTF8.GetBytes("changed"), signature));
    }

    [Fact]
    public void WrongPublicKeyIsRejected()
    {
        using var signer = RSA.Create(2048);
        using var other = RSA.Create(2048);
        var bytes = Encoding.UTF8.GetBytes("manifest");
        using var verifier = new RsaManifestSignatureVerifier(other.ExportSubjectPublicKeyInfoPem());

        Assert.False(verifier.Verify(bytes, signer.SignData(bytes, HashAlgorithmName.SHA256, RSASignaturePadding.Pss)));
    }

    [Fact]
    public void MissingSignatureIsRejected()
    {
        using var rsa = RSA.Create(2048);
        using var verifier = new RsaManifestSignatureVerifier(rsa.ExportSubjectPublicKeyInfoPem());
        Assert.False(verifier.Verify(Encoding.UTF8.GetBytes("manifest"), []));
    }
}

public sealed class SecurePathResolverTests
{
    [Theory]
    [InlineData("../escape.txt")]
    [InlineData("mods/../../escape.txt")]
    [InlineData("C:/Windows/win.ini")]
    [InlineData("\\\\server\\share\\escape.txt")]
    [InlineData("\\\\?\\C:\\escape.txt")]
    [InlineData("\\\\.\\PhysicalDrive0")]
    public void UnsafePathIsBlocked(string path)
    {
        using var directory = new TemporaryDirectory();
        var resolver = new SecurePathResolver(directory.Path);
        var exception = Assert.Throws<LauncherException>(() => resolver.ResolveFile(path));
        Assert.StartsWith("PATH-", exception.ErrorCode, StringComparison.Ordinal);
    }

    [Fact]
    public void NormalPathStaysInsideRoot()
    {
        using var directory = new TemporaryDirectory();
        var resolver = new SecurePathResolver(directory.Path);
        var resolved = resolver.ResolveFile("mods/client.jar");
        Assert.StartsWith(directory.Path, resolved, StringComparison.OrdinalIgnoreCase);
    }

    [Fact]
    public void ReparsePointInDestinationPathIsBlocked()
    {
        using var root = new TemporaryDirectory();
        using var outside = new TemporaryDirectory();
        var link = System.IO.Path.Combine(root.Path, "mods");
        try
        {
            Directory.CreateSymbolicLink(link, outside.Path);
        }
        catch (Exception linkError) when (linkError is UnauthorizedAccessException or IOException)
        {
            return;
        }

        var resolver = new SecurePathResolver(root.Path);
        var exception = Assert.Throws<LauncherException>(() => resolver.ResolveFile("mods/client.jar"));
        Assert.Equal("PATH-LINK", exception.ErrorCode);
    }
}

public sealed class AtomicSettingsStoreTests
{
    [Fact]
    public async Task MissingFileLoadsSafeDefaults()
    {
        using var directory = new TemporaryDirectory();
        using var store = new AtomicJsonSettingsStore(NullLogger<AtomicJsonSettingsStore>.Instance, directory.Path);
        var settings = await store.LoadAsync(TestContext.Current.CancellationToken);
        Assert.Equal(4096, settings.MaximumRamMb);
    }

    [Fact]
    public async Task SaveIsAtomicAndRoundTrips()
    {
        using var directory = new TemporaryDirectory();
        using var store = new AtomicJsonSettingsStore(NullLogger<AtomicJsonSettingsStore>.Instance, directory.Path);
        await store.SaveAsync(new LauncherSettings { MaximumRamMb = 6144 }, TestContext.Current.CancellationToken);
        var loaded = await store.LoadAsync(TestContext.Current.CancellationToken);

        Assert.Equal(6144, loaded.MaximumRamMb);
        Assert.False(File.Exists(System.IO.Path.Combine(directory.Path, "settings.json.tmp")));
    }

    [Fact]
    public async Task DamagedFileIsPreservedAndDefaultsAreLoaded()
    {
        using var directory = new TemporaryDirectory();
        await File.WriteAllTextAsync(System.IO.Path.Combine(directory.Path, "settings.json"), "{broken", TestContext.Current.CancellationToken);
        using var store = new AtomicJsonSettingsStore(NullLogger<AtomicJsonSettingsStore>.Instance, directory.Path);
        var loaded = await store.LoadAsync(TestContext.Current.CancellationToken);

        Assert.Equal(4096, loaded.MaximumRamMb);
        Assert.NotEmpty(Directory.GetFiles(directory.Path, "settings.json.corrupt-*"));
    }

    [Fact]
    public async Task PreviousValidConfigurationIsKeptAsBackup()
    {
        using var directory = new TemporaryDirectory();
        using var store = new AtomicJsonSettingsStore(NullLogger<AtomicJsonSettingsStore>.Instance, directory.Path);
        await store.SaveAsync(new LauncherSettings { MaximumRamMb = 4096 }, TestContext.Current.CancellationToken);
        await store.SaveAsync(new LauncherSettings { MaximumRamMb = 6144 }, TestContext.Current.CancellationToken);
        Assert.True(File.Exists(System.IO.Path.Combine(directory.Path, "settings.json.bak")));
    }
}

internal sealed class TemporaryDirectory : IDisposable
{
    public TemporaryDirectory()
    {
        Path = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "MyClientLauncher.Tests", Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(Path);
    }

    public string Path { get; }

    public void Dispose()
    {
        if (Directory.Exists(Path)) Directory.Delete(Path, recursive: true);
    }
}
