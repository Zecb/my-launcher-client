using System.Collections.Concurrent;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Microsoft.Extensions.Logging.Abstractions;
using MyClientLauncher.Core;
using MyClientLauncher.Infrastructure;

namespace MyClientLauncher.Infrastructure.Tests;

public sealed class ClientUpdateIntegrationTests
{
    [Fact]
    public async Task SignedTwoFileUpdateCheckRepairAndPreservationWorkEndToEnd()
    {
        using var root = new TemporaryDirectory();
        using var rsa = RSA.Create(2048);
        var hash = new Sha256HashService();
        var first = Encoding.UTF8.GetBytes("first-managed-file");
        var second = Encoding.UTF8.GetBytes("second-managed-file");
        var manifest = CreateManifest(hash, first, second);
        var manifestBytes = JsonSerializer.SerializeToUtf8Bytes(manifest, JsonDefaults.Strict);
        var signature = Encoding.UTF8.GetBytes(Convert.ToBase64String(
            rsa.SignData(manifestBytes, HashAlgorithmName.SHA256, RSASignaturePadding.Pss)));
        var oldFile = System.IO.Path.Combine(root.Path, "mods", "old.jar");
        var userFile = System.IO.Path.Combine(root.Path, "mods", "user-added.jar");
        var saveFile = System.IO.Path.Combine(root.Path, "saves", "world", "level.dat");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(oldFile)!);
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(saveFile)!);
        await File.WriteAllTextAsync(oldFile, "old", TestContext.Current.CancellationToken);
        await File.WriteAllTextAsync(userFile, "user", TestContext.Current.CancellationToken);
        await File.WriteAllTextAsync(saveFile, "save", TestContext.Current.CancellationToken);
        var responses = new Dictionary<string, byte[]>(StringComparer.Ordinal)
        {
            ["/manifest.json"] = manifestBytes,
            ["/manifest.sig"] = signature,
            ["/client/2.0.0/mods/a.jar"] = first,
            ["/client/2.0.0/config/client.json"] = second,
        };
        using var handler = new ResourceHandler(responses);
        using var client = new HttpClient(handler);
        using var downloads = new DownloadManager(client, hash, NullLogger<DownloadManager>.Instance, maximumParallelDownloads: 2);
        using var verifier = new RsaManifestSignatureVerifier(rsa.ExportSubjectPublicKeyInfoPem());
        using var service = new ClientUpdateService(
            client,
            downloads,
            hash,
            verifier,
            new ClientUpdateServiceOptions(
                new Uri("https://updates.test/manifest.json"),
                new Uri("https://updates.test/manifest.sig"),
                root.Path,
                SemVersion.Parse("1.0.0")),
            NullLogger<ClientUpdateService>.Instance,
            NullLogger<UpdateTransactionManager>.Instance);

        var initial = await service.CheckAsync(TestContext.Current.CancellationToken);
        Assert.Equal(2, initial.RequiredDownloads.Count);
        var result = await service.DownloadAndApplyAsync(new Progress<UpdateProgress>(), TestContext.Current.CancellationToken);
        Assert.True(result.Success);
        Assert.Equal(first, await File.ReadAllBytesAsync(System.IO.Path.Combine(root.Path, "mods", "a.jar"), TestContext.Current.CancellationToken));
        Assert.Equal(second, await File.ReadAllBytesAsync(System.IO.Path.Combine(root.Path, "config", "client.json"), TestContext.Current.CancellationToken));
        Assert.False(File.Exists(oldFile));
        Assert.True(File.Exists(userFile));
        Assert.True(File.Exists(saveFile));

        var repeated = await service.CheckAsync(TestContext.Current.CancellationToken);
        Assert.False(repeated.UpdateAvailable);
        Assert.Empty(repeated.RequiredDownloads);
        var payloadCallsBeforeRepair = handler.PayloadCalls;

        await File.WriteAllTextAsync(System.IO.Path.Combine(root.Path, "mods", "a.jar"), "corrupt", TestContext.Current.CancellationToken);
        var repair = await service.RepairAsync(new Progress<UpdateProgress>(), TestContext.Current.CancellationToken);

        Assert.True(repair.Success);
        Assert.Equal(2, repair.Checked);
        Assert.Equal(1, repair.Repaired);
        Assert.Equal(first, await File.ReadAllBytesAsync(System.IO.Path.Combine(root.Path, "mods", "a.jar"), TestContext.Current.CancellationToken));
        Assert.Equal(payloadCallsBeforeRepair + 1, handler.PayloadCalls);
    }

    [Fact]
    public async Task CorrectlySignedButDamagedJsonIsRejected()
    {
        using var root = new TemporaryDirectory();
        using var rsa = RSA.Create(2048);
        var broken = Encoding.UTF8.GetBytes("{not-json");
        var signature = Encoding.UTF8.GetBytes(Convert.ToBase64String(
            rsa.SignData(broken, HashAlgorithmName.SHA256, RSASignaturePadding.Pss)));
        using var handler = new ResourceHandler(new Dictionary<string, byte[]>
        {
            ["/manifest.json"] = broken,
            ["/manifest.sig"] = signature,
        });
        using var client = new HttpClient(handler);
        var hash = new Sha256HashService();
        using var downloads = new DownloadManager(client, hash, NullLogger<DownloadManager>.Instance);
        using var verifier = new RsaManifestSignatureVerifier(rsa.ExportSubjectPublicKeyInfoPem());
        using var service = new ClientUpdateService(
            client, downloads, hash, verifier,
            new ClientUpdateServiceOptions(new Uri("https://updates.test/manifest.json"), new Uri("https://updates.test/manifest.sig"),
                root.Path, SemVersion.Parse("1.0.0")),
            NullLogger<ClientUpdateService>.Instance, NullLogger<UpdateTransactionManager>.Instance);

        var exception = await Assert.ThrowsAsync<LauncherException>(() => service.CheckAsync(TestContext.Current.CancellationToken));
        Assert.Equal("MANIFEST-JSON", exception.ErrorCode);
    }

    private static ClientManifest CreateManifest(Sha256HashService hash, byte[] first, byte[] second) => new()
    {
        ClientId = "my-client",
        Version = "2.0.0",
        Channel = "stable",
        PublishedAtUtc = DateTimeOffset.Parse("2026-07-23T10:00:00Z", System.Globalization.CultureInfo.InvariantCulture),
        MinimumLauncherVersion = "1.0.0",
        MinecraftVersion = "1.21.4",
        Loader = new LoaderDescriptor { Type = "fabric", Version = "0.16.14" },
        BaseUrl = "https://updates.test/client/2.0.0/",
        Files =
        [
            new ManifestFile { Path = "mods/a.jar", Url = "mods/a.jar", Size = first.Length, Sha256 = hash.ComputeSha256(first) },
            new ManifestFile { Path = "config/client.json", Url = "config/client.json", Size = second.Length, Sha256 = hash.ComputeSha256(second) },
        ],
        RemovedFiles = ["mods/old.jar"],
        PreservedPaths = ["saves/**", "screenshots/**"],
        ManagedDirectories = ["mods", "config"],
    };

    private sealed class ResourceHandler(IReadOnlyDictionary<string, byte[]> responses) : HttpMessageHandler
    {
        private readonly ConcurrentDictionary<string, int> _calls = new(StringComparer.Ordinal);

        public int PayloadCalls => _calls.Where(pair => pair.Key.StartsWith("/client/", StringComparison.Ordinal)).Sum(pair => pair.Value);

        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
        {
            cancellationToken.ThrowIfCancellationRequested();
            var path = request.RequestUri?.AbsolutePath ?? string.Empty;
            _calls.AddOrUpdate(path, 1, (_, count) => count + 1);
            return Task.FromResult(responses.TryGetValue(path, out var payload)
                ? new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(payload) }
                : new HttpResponseMessage(HttpStatusCode.NotFound));
        }
    }
}
