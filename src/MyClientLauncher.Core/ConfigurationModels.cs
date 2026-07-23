namespace MyClientLauncher.Core;

public sealed class ProductOptions
{
    public string Name { get; set; } = "MyClient Launcher";
    public string ClientId { get; set; } = "my-client";
    public string SupportUrl { get; set; } = "REPLACE_ME";
}

public sealed class UpdateServiceOptions
{
    public string LauncherChannel { get; set; } = "stable";
    public string LauncherUpdateUrl { get; set; } = "REPLACE_ME";
    public string ClientManifestUrl { get; set; } = "REPLACE_ME/manifest.json";
    public string ClientManifestSignatureUrl { get; set; } = "REPLACE_ME/manifest.sig";
    public string NewsUrl { get; set; } = "REPLACE_ME/news.json";
    public string ManifestPublicKeyPem { get; set; } = "REPLACE_ME";
}

public sealed class MinecraftOptions
{
    public string Version { get; set; } = "REPLACE_ME";
    public string LoaderType { get; set; } = "Fabric";
    public string LoaderVersion { get; set; } = "REPLACE_ME";
}

public sealed class AuthenticationOptions
{
    public string MicrosoftClientId { get; set; } = "REPLACE_ME";
}

public sealed record ConfigurationValidationResult(IReadOnlyList<string> MissingSettings)
{
    public bool IsConfigured => MissingSettings.Count == 0;
}

public static class StartupConfigurationValidator
{
    public static ConfigurationValidationResult Validate(
        ProductOptions product,
        UpdateServiceOptions updates,
        MinecraftOptions minecraft,
        AuthenticationOptions authentication)
    {
        var missing = new List<string>();
        CheckUri(nameof(ProductOptions.SupportUrl), product.SupportUrl, missing, allowLoopbackHttp: false);
        CheckUri(nameof(UpdateServiceOptions.LauncherUpdateUrl), updates.LauncherUpdateUrl, missing, allowLoopbackHttp: true);
        CheckUri(nameof(UpdateServiceOptions.ClientManifestUrl), updates.ClientManifestUrl, missing, allowLoopbackHttp: true);
        CheckUri(nameof(UpdateServiceOptions.ClientManifestSignatureUrl), updates.ClientManifestSignatureUrl, missing, allowLoopbackHttp: true);
        CheckUri(nameof(UpdateServiceOptions.NewsUrl), updates.NewsUrl, missing, allowLoopbackHttp: true);
        Check(nameof(UpdateServiceOptions.ManifestPublicKeyPem), updates.ManifestPublicKeyPem, missing);
        Check(nameof(MinecraftOptions.Version), minecraft.Version, missing);
        Check(nameof(MinecraftOptions.LoaderVersion), minecraft.LoaderVersion, missing);
        Check(nameof(AuthenticationOptions.MicrosoftClientId), authentication.MicrosoftClientId, missing);
        if (updates.LauncherChannel is not ("stable" or "beta")) missing.Add(nameof(UpdateServiceOptions.LauncherChannel));
        return new ConfigurationValidationResult(missing);
    }

    private static void Check(string name, string? value, List<string> missing)
    {
        if (string.IsNullOrWhiteSpace(value) || value.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase)) missing.Add(name);
    }

    private static void CheckUri(string name, string? value, List<string> missing, bool allowLoopbackHttp)
    {
        if (string.IsNullOrWhiteSpace(value) || value.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase) ||
            !Uri.TryCreate(value, UriKind.Absolute, out var uri) ||
            (uri.Scheme != Uri.UriSchemeHttps && !(allowLoopbackHttp && uri.Scheme == Uri.UriSchemeHttp && uri.IsLoopback)))
        {
            missing.Add(name);
        }
    }
}
