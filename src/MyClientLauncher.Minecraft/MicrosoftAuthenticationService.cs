using System.Collections.Concurrent;
using System.Text.Json;
using CmlLib.Core.Auth;
using CmlLib.Core.Auth.Microsoft;
using CmlLib.Core.Auth.Microsoft.Sessions;
using Microsoft.Extensions.Logging;
using Microsoft.Identity.Client;
using MyClientLauncher.Core;
using XboxAuthNet.Game;
using XboxAuthNet.Game.Accounts;
using XboxAuthNet.Game.Msal;

namespace MyClientLauncher.Minecraft;

public interface ICmlSessionAccessor
{
    MSession GetRequiredSession(string accountId);
}

public sealed class MicrosoftAuthenticationService : IAuthenticationService, ICmlSessionAccessor, IDisposable
{
    private const string TokenCacheKey = "msal-token-cache-v1";
    private const string AccountIndexKey = "account-index-v1";
    private readonly string _clientId;
    private readonly HttpClient _httpClient;
    private readonly ITokenVault _vault;
    private readonly ILogger<MicrosoftAuthenticationService> _logger;
    private readonly SemaphoreSlim _initializationGate = new(1, 1);
    private readonly ConcurrentDictionary<string, MSession> _sessions = new(StringComparer.Ordinal);
    private IPublicClientApplication? _application;
    private string? _activeAccountId;

    public MicrosoftAuthenticationService(
        string clientId,
        HttpClient httpClient,
        ITokenVault vault,
        ILogger<MicrosoftAuthenticationService> logger)
    {
        _clientId = clientId;
        _httpClient = httpClient;
        _vault = vault;
        _logger = logger;
    }

    public async Task<AuthenticatedAccount> SignInAsync(CancellationToken cancellationToken)
    {
        var application = await GetApplicationAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            var result = await application
                .AcquireTokenInteractive(MsalClientHelper.XboxScopes)
                .WithUseEmbeddedWebView(false)
                .WithPrompt(Prompt.SelectAccount)
                .ExecuteAsync(cancellationToken)
                .ConfigureAwait(false);
            return await CompleteJavaAuthenticationAsync(result, cancellationToken).ConfigureAwait(false);
        }
        catch (MsalClientException exception) when (string.Equals(exception.ErrorCode, "authentication_canceled", StringComparison.OrdinalIgnoreCase))
        {
            throw new LauncherException("AUTH-CANCELLED", "Вход через Microsoft отменён.", exception);
        }
        catch (LauncherException)
        {
            throw;
        }
        catch (Exception exception)
        {
            throw new LauncherException("AUTH-FAILED", "Не удалось войти через Microsoft или подтвердить владение Minecraft Java Edition.", exception);
        }
    }

    public async Task<AuthenticatedAccount?> TryRestoreAsync(CancellationToken cancellationToken)
    {
        var accounts = await GetAccountsAsync(cancellationToken).ConfigureAwait(false);
        if (accounts.Count == 0) return null;
        var account = accounts[0];
        try { return await SwitchAsync(account.AccountId, cancellationToken).ConfigureAwait(false); }
        catch (LauncherException exception)
        {
            _logger.LogInformation(exception, "Silent Microsoft session restore failed");
            return null;
        }
    }

    public async Task<IReadOnlyList<AuthenticatedAccount>> GetAccountsAsync(CancellationToken cancellationToken)
    {
        var indexBytes = await _vault.RetrieveAsync(AccountIndexKey, cancellationToken).ConfigureAwait(false);
        if (indexBytes is null) return [];
        var identifiers = JsonSerializer.Deserialize<string[]>(indexBytes) ?? [];
        var accounts = new List<AuthenticatedAccount>();
        foreach (var identifier in identifiers.Distinct(StringComparer.Ordinal))
        {
            var metadata = await _vault.RetrieveAsync("account-" + identifier, cancellationToken).ConfigureAwait(false);
            if (metadata is null) continue;
            var account = JsonSerializer.Deserialize<AuthenticatedAccount>(metadata);
            if (account is not null) accounts.Add(account);
        }

        return accounts;
    }

    public async Task<AuthenticatedAccount> SwitchAsync(string accountId, CancellationToken cancellationToken)
    {
        var application = await GetApplicationAsync(cancellationToken).ConfigureAwait(false);
        var msalAccount = (await application.GetAccountsAsync().ConfigureAwait(false))
            .FirstOrDefault(account => string.Equals(account.HomeAccountId.Identifier, accountId, StringComparison.Ordinal));
        if (msalAccount is null) throw new LauncherException("AUTH-EXPIRED", "Сохранённая сессия истекла. Выполните вход снова.");
        try
        {
            var result = await application.AcquireTokenSilent(MsalClientHelper.XboxScopes, msalAccount)
                .ExecuteAsync(cancellationToken).ConfigureAwait(false);
            return await CompleteJavaAuthenticationAsync(result, cancellationToken).ConfigureAwait(false);
        }
        catch (MsalUiRequiredException exception)
        {
            throw new LauncherException("AUTH-EXPIRED", "Сохранённая сессия истекла. Выполните вход снова.", exception);
        }
    }

    public async Task SignOutAsync(CancellationToken cancellationToken)
    {
        if (_activeAccountId is not null) await RemoveAsync(_activeAccountId, cancellationToken).ConfigureAwait(false);
    }

    public async Task RemoveAsync(string accountId, CancellationToken cancellationToken)
    {
        var application = await GetApplicationAsync(cancellationToken).ConfigureAwait(false);
        var msalAccount = (await application.GetAccountsAsync().ConfigureAwait(false))
            .FirstOrDefault(account => string.Equals(account.HomeAccountId.Identifier, accountId, StringComparison.Ordinal));
        if (msalAccount is not null) await application.RemoveAsync(msalAccount).ConfigureAwait(false);
        _sessions.TryRemove(accountId, out _);
        await _vault.RemoveAsync("account-" + accountId, cancellationToken).ConfigureAwait(false);
        var accounts = await GetAccountsAsync(cancellationToken).ConfigureAwait(false);
        await StoreIndexAsync(accounts.Select(account => account.AccountId), cancellationToken).ConfigureAwait(false);
        if (_activeAccountId == accountId) _activeAccountId = null;
    }

    public MSession GetRequiredSession(string accountId)
        => _sessions.TryGetValue(accountId, out var session)
            ? session
            : throw new LauncherException("AUTH-REQUIRED", "Перед запуском Minecraft необходимо войти в Microsoft-аккаунт.");

    private async Task<AuthenticatedAccount> CompleteJavaAuthenticationAsync(
        AuthenticationResult result,
        CancellationToken cancellationToken)
    {
        var accountManager = new InMemoryXboxGameAccountManager(JEGameAccount.FromSessionStorage);
        var loginHandler = new JELoginHandlerBuilder()
            .WithHttpClient(_httpClient)
            .WithAccountManager(accountManager)
            .Build();
        var authenticator = loginHandler.CreateAuthenticatorWithNewAccount(cancellationToken);
        authenticator.AddMsalOAuth(await GetApplicationAsync(cancellationToken).ConfigureAwait(false), msal => msal.FromResult(result));
        authenticator.AddXboxAuthForJE(xbox => xbox.Basic());
        authenticator.AddForceJEAuthenticator();
        MSession session;
        try
        {
            session = await authenticator.ExecuteForLauncherAsync().ConfigureAwait(false);
        }
        catch (Exception exception)
        {
            throw new LauncherException("AUTH-NO-LICENSE", "Аккаунт не владеет Minecraft Java Edition или игровой профиль недоступен.", exception);
        }

        var accountId = result.Account.HomeAccountId.Identifier;
        if (string.IsNullOrWhiteSpace(session.Username) || string.IsNullOrWhiteSpace(session.UUID))
            throw new LauncherException("AUTH-PROFILE", "Игровой профиль Minecraft не содержит имени или UUID.");
        var ticket = new AuthenticatedAccount(accountId, session.Username, session.UUID, null, true);
        _sessions[accountId] = session;
        _activeAccountId = accountId;
        await _vault.StoreAsync("account-" + accountId, JsonSerializer.SerializeToUtf8Bytes(ticket), cancellationToken).ConfigureAwait(false);
        var stored = await GetAccountsAsync(cancellationToken).ConfigureAwait(false);
        await StoreIndexAsync(stored.Select(account => account.AccountId).Append(accountId), cancellationToken).ConfigureAwait(false);
        return ticket;
    }

    private async Task<IPublicClientApplication> GetApplicationAsync(CancellationToken cancellationToken)
    {
        if (string.IsNullOrWhiteSpace(_clientId) || _clientId.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase))
            throw new LauncherException("CFG-MICROSOFT", "Не настроен MICROSOFT_CLIENT_ID.");
        if (_application is not null) return _application;
        await _initializationGate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            if (_application is not null) return _application;
            var application = PublicClientApplicationBuilder.Create(_clientId)
                .WithAuthority(AzureCloudInstance.AzurePublic, AadAuthorityAudience.PersonalMicrosoftAccount)
                .WithDefaultRedirectUri()
                .Build();
            var existingCache = await _vault.RetrieveAsync(TokenCacheKey, cancellationToken).ConfigureAwait(false);
            application.UserTokenCache.SetBeforeAccess(args =>
            {
                if (existingCache is { Length: > 0 }) args.TokenCache.DeserializeMsalV3(existingCache, shouldClearExistingCache: true);
            });
            application.UserTokenCache.SetAfterAccess(args =>
            {
                if (!args.HasStateChanged) return;
                var bytes = args.TokenCache.SerializeMsalV3();
                existingCache = bytes;
                _vault.StoreAsync(TokenCacheKey, bytes, CancellationToken.None).GetAwaiter().GetResult();
            });
            _application = application;
            return application;
        }
        finally
        {
            _initializationGate.Release();
        }
    }

    private async Task StoreIndexAsync(IEnumerable<string> identifiers, CancellationToken cancellationToken)
    {
        var bytes = JsonSerializer.SerializeToUtf8Bytes(identifiers.Distinct(StringComparer.Ordinal).ToArray());
        await _vault.StoreAsync(AccountIndexKey, bytes, cancellationToken).ConfigureAwait(false);
    }

    public void Dispose() => _initializationGate.Dispose();
}
