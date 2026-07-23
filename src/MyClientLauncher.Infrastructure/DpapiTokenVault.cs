using System.Runtime.Versioning;
using System.Security.Cryptography;
using System.Text;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

[SupportedOSPlatform("windows")]
public sealed class DpapiTokenVault : ITokenVault
{
    private static readonly byte[] Entropy = Encoding.UTF8.GetBytes("MyClientLauncher.AccountVault.v1");
    private readonly string _directory;

    public DpapiTokenVault(string? directory = null)
    {
        if (!OperatingSystem.IsWindows()) throw new PlatformNotSupportedException("DPAPI token storage requires Windows.");
        _directory = directory ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "MyClientLauncher", "accounts");
    }

    public async Task StoreAsync(string accountId, ReadOnlyMemory<byte> value, CancellationToken cancellationToken)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(accountId);
        Directory.CreateDirectory(_directory);
        var protectedBytes = ProtectedData.Protect(value.ToArray(), Entropy, DataProtectionScope.CurrentUser);
        var path = GetPath(accountId);
        var temporary = path + ".tmp";
        await File.WriteAllBytesAsync(temporary, protectedBytes, cancellationToken).ConfigureAwait(false);
        File.Move(temporary, path, overwrite: true);
        CryptographicOperations.ZeroMemory(protectedBytes);
    }

    public async Task<byte[]?> RetrieveAsync(string accountId, CancellationToken cancellationToken)
    {
        var path = GetPath(accountId);
        if (!File.Exists(path)) return null;
        var protectedBytes = await File.ReadAllBytesAsync(path, cancellationToken).ConfigureAwait(false);
        try
        {
            return ProtectedData.Unprotect(protectedBytes, Entropy, DataProtectionScope.CurrentUser);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(protectedBytes);
        }
    }

    public Task RemoveAsync(string accountId, CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var path = GetPath(accountId);
        if (File.Exists(path)) File.Delete(path);
        return Task.CompletedTask;
    }

    private string GetPath(string accountId)
    {
        var hash = SHA256.HashData(Encoding.UTF8.GetBytes(accountId));
        return Path.Combine(_directory, Convert.ToHexStringLower(hash) + ".vault");
    }
}
