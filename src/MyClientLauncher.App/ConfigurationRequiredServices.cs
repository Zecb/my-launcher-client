using MyClientLauncher.Core;

namespace MyClientLauncher.App;

public sealed class ConfigurationRequiredClientUpdateService : IClientUpdateService
{
    private static LauncherException Error() => new("CFG-CLIENT-UPDATE", "Сначала заполните URL манифеста и открытый RSA-ключ в appsettings.json.");
    public Task<ClientUpdateCheckResult> CheckAsync(CancellationToken cancellationToken) => Task.FromException<ClientUpdateCheckResult>(Error());
    public Task<ClientUpdateResult> DownloadAndApplyAsync(IProgress<UpdateProgress> progress, CancellationToken cancellationToken) => Task.FromException<ClientUpdateResult>(Error());
    public Task<RepairResult> RepairAsync(IProgress<UpdateProgress> progress, CancellationToken cancellationToken) => Task.FromException<RepairResult>(Error());
    public Task RecoverInterruptedUpdateAsync(CancellationToken cancellationToken) => Task.FromException(Error());
}

public sealed class ConfigurationRequiredNewsService : INewsService
{
    public Task<NewsDocument> GetAsync(CancellationToken cancellationToken) => Task.FromResult(new NewsDocument(1, []));
}
