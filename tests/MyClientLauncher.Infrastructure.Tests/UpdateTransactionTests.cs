using System.Text.Json;
using Microsoft.Extensions.Logging.Abstractions;
using MyClientLauncher.Core;
using MyClientLauncher.Infrastructure;

namespace MyClientLauncher.Infrastructure.Tests;

public sealed class UpdateTransactionTests
{
    [Fact]
    public async Task VerifiedFilesAreAppliedAndVersionIsCommitted()
    {
        using var root = new TemporaryDirectory();
        using var staging = new TemporaryDirectory();
        var hash = new Sha256HashService();
        var payload = "new-client";
        var stagedFile = System.IO.Path.Combine(staging.Path, "mods", "client.jar");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(stagedFile)!);
        await File.WriteAllTextAsync(stagedFile, payload, TestContext.Current.CancellationToken);
        var file = CreateFile("mods/client.jar", payload, hash);
        var manager = CreateManager(root.Path, hash);

        await manager.ApplyAsync(CreateManifest([file]), staging.Path, [file], [], null, TestContext.Current.CancellationToken);

        Assert.Equal(payload, await File.ReadAllTextAsync(System.IO.Path.Combine(root.Path, "mods", "client.jar"), TestContext.Current.CancellationToken));
        Assert.Equal("2.0.0", await File.ReadAllTextAsync(System.IO.Path.Combine(root.Path, ".myclient", "installed-version"), TestContext.Current.CancellationToken));
    }

    [Fact]
    public async Task ManagedRemovalIsApplied()
    {
        using var root = new TemporaryDirectory();
        using var staging = new TemporaryDirectory();
        var old = System.IO.Path.Combine(root.Path, "mods", "old.jar");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(old)!);
        await File.WriteAllTextAsync(old, "old", TestContext.Current.CancellationToken);
        var manager = CreateManager(root.Path, new Sha256HashService());

        await manager.ApplyAsync(CreateManifest([]), staging.Path, [], ["mods/old.jar"], null, TestContext.Current.CancellationToken);

        Assert.False(File.Exists(old));
    }

    [Fact]
    public async Task FinalVerificationFailureRollsBackOriginalFile()
    {
        using var root = new TemporaryDirectory();
        using var staging = new TemporaryDirectory();
        var hash = new Sha256HashService();
        var destination = System.IO.Path.Combine(root.Path, "mods", "client.jar");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(destination)!);
        await File.WriteAllTextAsync(destination, "original", TestContext.Current.CancellationToken);
        var stagedFile = System.IO.Path.Combine(staging.Path, "mods", "client.jar");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(stagedFile)!);
        await File.WriteAllTextAsync(stagedFile, "replacement", TestContext.Current.CancellationToken);
        var replacement = CreateFile("mods/client.jar", "replacement", hash);
        var missing = CreateFile("mods/required.jar", "not-staged", hash);
        var manager = CreateManager(root.Path, hash);

        var exception = await Assert.ThrowsAsync<LauncherException>(() => manager.ApplyAsync(
            CreateManifest([replacement, missing]), staging.Path, [replacement], [], null, TestContext.Current.CancellationToken));

        Assert.Equal("UPDATE-ROLLBACK", exception.ErrorCode);
        Assert.Equal("original", await File.ReadAllTextAsync(destination, TestContext.Current.CancellationToken));
    }

    [Fact]
    public async Task InterruptedApplyingTransactionIsRecovered()
    {
        using var root = new TemporaryDirectory();
        using var staging = new TemporaryDirectory();
        var hash = new Sha256HashService();
        var destination = System.IO.Path.Combine(root.Path, "mods", "client.jar");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(destination)!);
        await File.WriteAllTextAsync(destination, "partial-new", TestContext.Current.CancellationToken);
        var backupRoot = System.IO.Path.Combine(root.Path, ".myclient-update", "backup", "tx1");
        var backup = System.IO.Path.Combine(backupRoot, "mods", "client.jar");
        Directory.CreateDirectory(System.IO.Path.GetDirectoryName(backup)!);
        await File.WriteAllTextAsync(backup, "original", TestContext.Current.CancellationToken);
        var originalHash = hash.ComputeSha256(System.Text.Encoding.UTF8.GetBytes("original"));
        var journal = new UpdateTransactionJournal(
            "tx1", UpdateTransactionStage.Applying, "2.0.0", staging.Path, backupRoot,
            [new TransactionEntry("mods/client.jar", true, originalHash)], DateTimeOffset.UtcNow);
        var journalPath = System.IO.Path.Combine(root.Path, ".myclient-update", "transaction.json");
        await File.WriteAllTextAsync(journalPath, JsonSerializer.Serialize(journal, JsonDefaults.Strict), TestContext.Current.CancellationToken);
        var manager = CreateManager(root.Path, hash);

        await manager.RecoverAsync(TestContext.Current.CancellationToken);

        Assert.Equal("original", await File.ReadAllTextAsync(destination, TestContext.Current.CancellationToken));
        var recovered = JsonSerializer.Deserialize<UpdateTransactionJournal>(
            await File.ReadAllTextAsync(journalPath, TestContext.Current.CancellationToken), JsonDefaults.Strict);
        Assert.Equal(UpdateTransactionStage.None, recovered?.Stage);
    }

    private static UpdateTransactionManager CreateManager(string root, IHashService hash)
        => new(root, hash, NullLogger<UpdateTransactionManager>.Instance);

    private static ManifestFile CreateFile(string path, string content, Sha256HashService hash) => new()
    {
        Path = path,
        Url = path,
        Size = System.Text.Encoding.UTF8.GetByteCount(content),
        Sha256 = hash.ComputeSha256(System.Text.Encoding.UTF8.GetBytes(content)),
        Required = true,
    };

    private static ClientManifest CreateManifest(IReadOnlyList<ManifestFile> files) => new()
    {
        ClientId = "my-client",
        Version = "2.0.0",
        Channel = "stable",
        PublishedAtUtc = DateTimeOffset.UtcNow,
        MinimumLauncherVersion = "1.0.0",
        MinecraftVersion = "1.21.4",
        Loader = new LoaderDescriptor { Type = "fabric", Version = "0.16.14" },
        BaseUrl = "https://example.test/client/",
        Files = files,
    };
}
