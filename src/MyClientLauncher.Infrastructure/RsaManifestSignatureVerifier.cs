using System.Security.Cryptography;
using System.Text;
using MyClientLauncher.Core;

namespace MyClientLauncher.Infrastructure;

public sealed class RsaManifestSignatureVerifier : IManifestSignatureVerifier, IDisposable
{
    private readonly RSA? _rsa;
    private readonly LauncherException? _configurationError;

    public RsaManifestSignatureVerifier(string publicKeyPem)
    {
        if (string.IsNullOrWhiteSpace(publicKeyPem) || publicKeyPem.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase))
        {
            _configurationError = new LauncherException("CFG-PUBLIC-KEY", "Не настроен открытый ключ подписи манифеста.");
            return;
        }

        _rsa = RSA.Create();
        try
        {
            _rsa.ImportFromPem(publicKeyPem);
        }
        catch (CryptographicException exception)
        {
            _rsa.Dispose();
            _rsa = null;
            _configurationError = new LauncherException("CFG-PUBLIC-KEY", "Открытый ключ манифеста имеет неверный формат.", exception);
        }
    }

    public bool Verify(ReadOnlySpan<byte> manifestBytes, ReadOnlySpan<byte> signatureBytes)
    {
        if (_configurationError is not null) throw _configurationError;
        if (_rsa is null || signatureBytes.IsEmpty) return false;
        var signature = DecodeSignature(signatureBytes);
        return signature.Length > 0 && _rsa.VerifyData(
            manifestBytes,
            signature,
            HashAlgorithmName.SHA256,
            RSASignaturePadding.Pss);
    }

    public void Dispose() => _rsa?.Dispose();

    private static byte[] DecodeSignature(ReadOnlySpan<byte> signature)
    {
        try
        {
            var text = Encoding.UTF8.GetString(signature).Trim();
            return Convert.FromBase64String(text);
        }
        catch (FormatException)
        {
            return signature.ToArray();
        }
    }
}
