using System.Text.Json;
using Microsoft.Extensions.Logging;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed class UpdateTransactionManager
{
    private readonly SecurePathResolver _paths;
    private readonly IHashService _hashService;
    private readonly ILogger<UpdateTransactionManager> _logger;
    private readonly string _workRoot;
    private readonly string _journalPath;

    public UpdateTransactionManager(string clientRoot, IHashService hashService, ILogger<UpdateTransactionManager> logger)
    {
        _paths = new SecurePathResolver(clientRoot);
        _hashService = hashService;
        _logger = logger;
        _workRoot = Path.Combine(_paths.Root, ".myclient-update");
        _journalPath = Path.Combine(_workRoot, "transaction.json");
    }

    public Task RecordDownloadedAsync(string targetVersion, string stagingDirectory, CancellationToken cancellationToken)
    {
        var transactionId = Guid.NewGuid().ToString("N");
        var journal = new UpdateTransactionJournal(
            transactionId,
            UpdateTransactionStage.Downloaded,
            targetVersion,
            stagingDirectory,
            Path.Combine(_workRoot, "backup", transactionId),
            [],
            DateTimeOffset.UtcNow);
        return SaveJournalAsync(journal, cancellationToken);
    }

    public async Task ApplyAsync(
        ClientManifest manifest,
        string stagingDirectory,
        IReadOnlyList<ManifestFile> filesToApply,
        IReadOnlyList<string> filesToRemove,
        IProgress<UpdateProgress>? progress,
        CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var transactionId = Guid.NewGuid().ToString("N");
        var backupRoot = Path.Combine(_workRoot, "backup", transactionId);
        var entries = new List<TransactionEntry>();
        Directory.CreateDirectory(backupRoot);

        foreach (var file in filesToApply)
        {
            var destination = _paths.ResolveFile(file.Path);
            entries.Add(await CreateEntryAsync(file.Path, destination, backupRoot, cancellationToken).ConfigureAwait(false));
        }

        foreach (var relativePath in filesToRemove.Except(filesToApply.Select(file => file.Path), StringComparer.OrdinalIgnoreCase))
        {
            var destination = _paths.ResolveFile(relativePath);
            entries.Add(await CreateEntryAsync(relativePath, destination, backupRoot, cancellationToken).ConfigureAwait(false));
        }

        foreach (var metadataPath in new[] { ".myclient/installed-version", ".myclient/managed-files.json" })
        {
            if (entries.Any(entry => string.Equals(entry.RelativePath, metadataPath, StringComparison.OrdinalIgnoreCase))) continue;
            entries.Add(await CreateEntryAsync(metadataPath, _paths.ResolveFile(metadataPath), backupRoot, cancellationToken).ConfigureAwait(false));
        }

        var journal = new UpdateTransactionJournal(
            transactionId,
            UpdateTransactionStage.Verified,
            manifest.Version,
            stagingDirectory,
            backupRoot,
            entries,
            DateTimeOffset.UtcNow);
        await SaveJournalAsync(journal, cancellationToken).ConfigureAwait(false);

        // Cancellation is deliberately not observed after this point. The atomic apply/rollback section must finish.
        journal = journal with { Stage = UpdateTransactionStage.Applying };
        await SaveJournalAsync(journal, CancellationToken.None).ConfigureAwait(false);
        progress?.Report(new UpdateProgress(LauncherState.ApplyingClientUpdate, "Применение обновления — не закрывайте приложение"));

        try
        {
            foreach (var file in filesToApply)
            {
                var source = new SecurePathResolver(stagingDirectory).ResolveFile(file.Path);
                var destination = _paths.ResolveFile(file.Path);
                Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
                File.Move(source, destination, overwrite: true);
            }

            foreach (var relativePath in filesToRemove)
            {
                var destination = _paths.ResolveFile(relativePath);
                if (File.Exists(destination)) File.Delete(destination);
            }

            foreach (var file in manifest.Files.Where(file => file.Required))
            {
                var path = _paths.ResolveFile(file.Path);
                if (!File.Exists(path)) throw new InvalidDataException($"Required file is missing after apply: {file.Path}");
                var actual = await _hashService.ComputeFileSha256Async(path, CancellationToken.None).ConfigureAwait(false);
                if (!string.Equals(actual, file.Sha256, StringComparison.Ordinal))
                    throw new InvalidDataException($"Final verification failed for {file.Path}");
            }

            var metadataDirectory = Path.Combine(_paths.Root, ".myclient");
            Directory.CreateDirectory(metadataDirectory);
            await WriteAtomicTextAsync(Path.Combine(metadataDirectory, "installed-version"), manifest.Version, CancellationToken.None).ConfigureAwait(false);
            await WriteAtomicTextAsync(
                Path.Combine(metadataDirectory, "managed-files.json"),
                JsonSerializer.Serialize(manifest.Files.Select(file => file.Path).Order(StringComparer.Ordinal).ToArray(), JsonDefaults.Strict),
                CancellationToken.None).ConfigureAwait(false);
            journal = journal with { Stage = UpdateTransactionStage.Committed };
            await SaveJournalAsync(journal, CancellationToken.None).ConfigureAwait(false);
            TryDeleteDirectory(backupRoot);
            TryDeleteDirectory(stagingDirectory);
        }
        catch (Exception exception)
        {
            _logger.LogError(exception, "Update transaction {TransactionId} failed; rollback started", transactionId);
            await SaveJournalAsync(journal with { Stage = UpdateTransactionStage.RollbackRequired }, CancellationToken.None).ConfigureAwait(false);
            progress?.Report(new UpdateProgress(LauncherState.RollingBack, "Ошибка применения. Восстанавливаем предыдущую версию."));
            await RollbackAsync(journal, CancellationToken.None).ConfigureAwait(false);
            throw new LauncherException("UPDATE-ROLLBACK", "Обновление не применено; предыдущая версия восстановлена.", exception);
        }
    }

    public async Task RecoverAsync(CancellationToken cancellationToken)
    {
        if (!File.Exists(_journalPath)) return;
        UpdateTransactionJournal? journal;
        try
        {
            await using var stream = File.OpenRead(_journalPath);
            journal = await JsonSerializer.DeserializeAsync<UpdateTransactionJournal>(stream, JsonDefaults.Strict, cancellationToken).ConfigureAwait(false);
        }
        catch (Exception exception) when (exception is JsonException or IOException)
        {
            throw new LauncherException("JOURNAL-DAMAGED", "Журнал незавершённого обновления повреждён. Требуется ручная диагностика.", exception);
        }

        if (journal is null) return;
        if (journal.Stage is UpdateTransactionStage.Applying or UpdateTransactionStage.RollbackRequired)
        {
            _logger.LogWarning("Recovering interrupted update transaction {TransactionId}", journal.TransactionId);
            await RollbackAsync(journal, cancellationToken).ConfigureAwait(false);
        }
        else if (journal.Stage is UpdateTransactionStage.Downloaded or UpdateTransactionStage.Verified)
        {
            TryDeleteDirectory(journal.StagingDirectory);
            TryDeleteDirectory(journal.BackupDirectory);
            await SaveJournalAsync(journal with { Stage = UpdateTransactionStage.None }, cancellationToken).ConfigureAwait(false);
        }
    }

    private async Task<TransactionEntry> CreateEntryAsync(
        string relativePath,
        string destination,
        string backupRoot,
        CancellationToken cancellationToken)
    {
        if (!File.Exists(destination)) return new TransactionEntry(relativePath, false, null);
        var backup = Path.Combine(backupRoot, relativePath.Replace('/', Path.DirectorySeparatorChar));
        Directory.CreateDirectory(Path.GetDirectoryName(backup)!);
        File.Copy(destination, backup, overwrite: true);
        var hash = await _hashService.ComputeFileSha256Async(destination, cancellationToken).ConfigureAwait(false);
        return new TransactionEntry(relativePath, true, hash);
    }

    private async Task RollbackAsync(UpdateTransactionJournal journal, CancellationToken cancellationToken)
    {
        foreach (var entry in journal.Entries.Reverse())
        {
            cancellationToken.ThrowIfCancellationRequested();
            var destination = _paths.ResolveFile(entry.RelativePath);
            var backup = Path.Combine(journal.BackupDirectory, entry.RelativePath.Replace('/', Path.DirectorySeparatorChar));
            if (entry.HadOriginal)
            {
                if (!File.Exists(backup))
                    throw new LauncherException("ROLLBACK-MISSING", $"Резервная копия отсутствует: {entry.RelativePath}");
                Directory.CreateDirectory(Path.GetDirectoryName(destination)!);
                File.Move(backup, destination, overwrite: true);
                var restoredHash = await _hashService.ComputeFileSha256Async(destination, cancellationToken).ConfigureAwait(false);
                if (!string.Equals(restoredHash, entry.OriginalSha256, StringComparison.Ordinal))
                    throw new LauncherException("ROLLBACK-HASH", $"Не удалось проверить восстановленный файл: {entry.RelativePath}");
            }
            else if (File.Exists(destination))
            {
                File.Delete(destination);
            }
        }

        await SaveJournalAsync(journal with { Stage = UpdateTransactionStage.None }, cancellationToken).ConfigureAwait(false);
        TryDeleteDirectory(journal.BackupDirectory);
        TryDeleteDirectory(journal.StagingDirectory);
    }

    private async Task SaveJournalAsync(UpdateTransactionJournal journal, CancellationToken cancellationToken)
    {
        Directory.CreateDirectory(_workRoot);
        var temporary = _journalPath + ".tmp";
        await using (var stream = new FileStream(temporary, FileMode.Create, FileAccess.Write, FileShare.None, 64 * 1024, FileOptions.Asynchronous | FileOptions.WriteThrough))
        {
            await JsonSerializer.SerializeAsync(stream, journal, JsonDefaults.Strict, cancellationToken).ConfigureAwait(false);
            await stream.FlushAsync(cancellationToken).ConfigureAwait(false);
            stream.Flush(flushToDisk: true);
        }

        File.Move(temporary, _journalPath, overwrite: true);
    }

    private static async Task WriteAtomicTextAsync(string path, string value, CancellationToken cancellationToken)
    {
        var temporary = path + ".tmp";
        await File.WriteAllTextAsync(temporary, value, cancellationToken).ConfigureAwait(false);
        File.Move(temporary, path, overwrite: true);
    }

    private void TryDeleteDirectory(string path)
    {
        try
        {
            var fullPath = Path.GetFullPath(path);
            var workPrefix = Path.TrimEndingDirectorySeparator(Path.GetFullPath(_workRoot)) + Path.DirectorySeparatorChar;
            if (Directory.Exists(fullPath) && fullPath.StartsWith(workPrefix, StringComparison.OrdinalIgnoreCase))
                Directory.Delete(fullPath, recursive: true);
        }
        catch (IOException exception)
        {
            _logger.LogWarning(exception, "Could not clean transaction directory {Directory}", path);
        }
    }
}

public sealed record TransactionEntry(string RelativePath, bool HadOriginal, string? OriginalSha256);

public sealed record UpdateTransactionJournal(
    string TransactionId,
    UpdateTransactionStage Stage,
    string TargetVersion,
    string StagingDirectory,
    string BackupDirectory,
    IReadOnlyList<TransactionEntry> Entries,
    DateTimeOffset CreatedAtUtc);
