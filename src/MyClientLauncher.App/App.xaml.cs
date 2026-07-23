using System.Diagnostics;
using System.Net.Http.Headers;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Windows;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using Microsoft.Extensions.Logging.Abstractions;
using MyClientLauncher.App.ViewModels;
using MyClientLauncher.Core;
using MyClientLauncher.Infrastructure;
using MyClientLauncher.Minecraft;
using MyClientLauncher.Updater;
using Serilog;
using Velopack;

namespace MyClientLauncher.App;

public partial class App : Application
{
    private readonly SingleInstanceCoordinator _singleInstance;
    private ServiceProvider? _services;

    private App(SingleInstanceCoordinator singleInstance) => _singleInstance = singleInstance;

    [STAThread]
    public static void Main()
    {
        VelopackApp.Build().Run();
        using var singleInstance = new SingleInstanceCoordinator("MyClientLauncher");
        if (!singleInstance.IsPrimary)
        {
            singleInstance.SignalPrimary();
            return;
        }

        var application = new App(singleInstance);
        application.InitializeComponent();
        application.Run();
    }

    protected override async void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        var paths = new AppPaths();
        ConfigureSerilog(paths);
        try
        {
            _services = await BuildServicesAsync(paths).ConfigureAwait(true);
            RegisterGlobalErrorHandling();
            var localization = _services.GetRequiredService<LocalizationService>();
            var settings = _services.GetRequiredService<LauncherSettings>();
            localization.Apply(settings.Language);
            var window = _services.GetRequiredService<MainWindow>();
            MainWindow = window;
            _singleInstance.ActivationRequested += (_, _) => Dispatcher.BeginInvoke(() => ActivateMainWindow(window));
            window.Show();
            await window.ViewModel.InitializeAsync().ConfigureAwait(true);
        }
        catch (Exception exception)
        {
            Log.Fatal(exception, "Launcher startup failed");
            MessageBox.Show(
                "Лаунчер не удалось запустить. Подробности находятся в папке логов.\n\n" + exception.Message,
                "MyClient Launcher",
                MessageBoxButton.OK,
                MessageBoxImage.Error);
            Shutdown(1);
        }
    }

    protected override void OnExit(ExitEventArgs e)
    {
        if (MainWindow?.DataContext is MainViewModel viewModel &&
            !(viewModel.State == LauncherState.GameRunning && viewModel.Settings.CloseAfterLaunch))
            viewModel.RequestCancellation();
        _services?.Dispose();
        Log.CloseAndFlush();
        base.OnExit(e);
    }

    private static async Task<ServiceProvider> BuildServicesAsync(AppPaths paths)
    {
        var environment =
#if DEBUG
            "Development";
#else
            "Production";
#endif
        var configuration = new ConfigurationBuilder()
            .SetBasePath(AppContext.BaseDirectory)
            .AddJsonFile("appsettings.json", optional: false, reloadOnChange: false)
            .AddJsonFile($"appsettings.{environment}.json", optional: true, reloadOnChange: false)
            .AddEnvironmentVariables("MYCLIENT_")
            .Build();
        var product = configuration.GetSection("Product").Get<ProductOptions>() ?? new ProductOptions();
        var updates = configuration.GetSection("Updates").Get<UpdateServiceOptions>() ?? new UpdateServiceOptions();
        var minecraft = configuration.GetSection("Minecraft").Get<MinecraftOptions>() ?? new MinecraftOptions();
        var authentication = configuration.GetSection("Authentication").Get<AuthenticationOptions>() ?? new AuthenticationOptions();
        var configurationValidation = StartupConfigurationValidator.Validate(product, updates, minecraft, authentication);
        var settingsStore = new AtomicJsonSettingsStore(NullLogger<AtomicJsonSettingsStore>.Instance, paths.Settings);
        var settings = await settingsStore.LoadAsync(CancellationToken.None).ConfigureAwait(false);
        var httpClient = new HttpClient
        {
            Timeout = TimeSpan.FromMinutes(5),
            DefaultRequestVersion = new Version(2, 0),
            DefaultVersionPolicy = HttpVersionPolicy.RequestVersionOrLower,
        };
        httpClient.DefaultRequestHeaders.UserAgent.Add(new ProductInfoHeaderValue("MyClientLauncher", "1.0.0"));

        var services = new ServiceCollection();
        services.AddSingleton(paths);
        services.AddSingleton<IConfiguration>(configuration);
        services.AddSingleton(product);
        services.AddSingleton(updates);
        services.AddSingleton(minecraft);
        services.AddSingleton(authentication);
        services.AddSingleton(configurationValidation);
        services.AddSingleton(settings);
        services.AddSingleton(httpClient);
        services.AddSingleton<ISettingsStore>(settingsStore);
        services.AddSingleton<IHashService, Sha256HashService>();
        services.AddSingleton<IUserInteractionService, WpfUserInteractionService>();
        services.AddSingleton<LocalizationService>();
        services.AddLogging(builder => builder.ClearProviders().AddSerilog(Log.Logger, dispose: false));
        services.AddSingleton<IDownloadManager>(provider => new DownloadManager(
            httpClient,
            provider.GetRequiredService<IHashService>(),
            provider.GetRequiredService<ILogger<DownloadManager>>(),
            settings.ParallelDownloads));
        services.AddSingleton<ITokenVault>(_ => new DpapiTokenVault(paths.Accounts));
        services.AddSingleton<MicrosoftAuthenticationService>(provider => new MicrosoftAuthenticationService(
            authentication.MicrosoftClientId,
            httpClient,
            provider.GetRequiredService<ITokenVault>(),
            provider.GetRequiredService<ILogger<MicrosoftAuthenticationService>>()));
        services.AddSingleton<IAuthenticationService>(provider => provider.GetRequiredService<MicrosoftAuthenticationService>());
        services.AddSingleton<ICmlSessionAccessor>(provider => provider.GetRequiredService<MicrosoftAuthenticationService>());
        services.AddSingleton<IJavaDiscoveryService, JavaDiscoveryService>();
        services.AddSingleton<IMinecraftService, CmlMinecraftService>();
        services.AddSingleton<ILauncherUpdateService>(provider => new VelopackLauncherUpdateService(
            updates.LauncherUpdateUrl,
            provider.GetRequiredService<ILogger<VelopackLauncherUpdateService>>()));

        if (TryCreateClientUpdateOptions(updates, settings, out var clientOptions))
        {
            services.AddSingleton(clientOptions);
            services.AddSingleton<IManifestSignatureVerifier>(_ => new RsaManifestSignatureVerifier(updates.ManifestPublicKeyPem));
            services.AddSingleton<IClientUpdateService, ClientUpdateService>();
        }
        else
        {
            services.AddSingleton<IClientUpdateService, ConfigurationRequiredClientUpdateService>();
        }

        if (Uri.TryCreate(updates.NewsUrl, UriKind.Absolute, out var newsUri) && IsAllowedServiceUri(newsUri))
        {
            services.AddSingleton<INewsService>(provider => new NewsService(
                httpClient,
                newsUri,
                provider.GetRequiredService<ILogger<NewsService>>(),
                paths.Cache));
        }
        else
        {
            services.AddSingleton<INewsService, ConfigurationRequiredNewsService>();
        }

        services.AddSingleton<SettingsViewModel>();
        services.AddSingleton<MainViewModel>();
        services.AddSingleton<MainWindow>();
        return services.BuildServiceProvider(new ServiceProviderOptions { ValidateOnBuild = true, ValidateScopes = true });
    }

    private static bool TryCreateClientUpdateOptions(
        UpdateServiceOptions updates,
        LauncherSettings settings,
        out ClientUpdateServiceOptions options)
    {
        options = null!;
        if (updates.ManifestPublicKeyPem.Contains("REPLACE_ME", StringComparison.OrdinalIgnoreCase) ||
            !Uri.TryCreate(updates.ClientManifestUrl, UriKind.Absolute, out var manifestUri) ||
            !Uri.TryCreate(updates.ClientManifestSignatureUrl, UriKind.Absolute, out var signatureUri) ||
            !IsAllowedServiceUri(manifestUri) || !IsAllowedServiceUri(signatureUri)) return false;
        options = new ClientUpdateServiceOptions(
            manifestUri,
            signatureUri,
            settings.ClientDirectory,
            SemVersion.Parse(Assembly.GetExecutingAssembly().GetName().Version?.ToString(3) ?? "1.0.0"),
            settings.UpdateChannel,
            settings.ManagementMode);
        return true;
    }

    private static bool IsAllowedServiceUri(Uri uri)
    {
        if (uri.Scheme == Uri.UriSchemeHttps) return true;
#if DEBUG
        return uri.Scheme == Uri.UriSchemeHttp && uri.IsLoopback;
#else
        return false;
#endif
    }

    private static void ConfigureSerilog(AppPaths paths)
    {
        Log.Logger = new LoggerConfiguration()
            .MinimumLevel.Information()
            .Enrich.FromLogContext()
            .Enrich.WithProperty("Application", "MyClientLauncher")
            .Enrich.WithProperty("Version", Assembly.GetExecutingAssembly().GetName().Version?.ToString() ?? "unknown")
            .WriteTo.File(
                Path.Combine(paths.Logs, "launcher-.log"),
                formatProvider: CultureInfo.InvariantCulture,
                rollingInterval: RollingInterval.Day,
                retainedFileCountLimit: 14,
                fileSizeLimitBytes: 20 * 1024 * 1024,
                rollOnFileSizeLimit: true,
                shared: true)
            .WriteTo.File(
                Path.Combine(paths.Logs, "errors-.log"),
                restrictedToMinimumLevel: Serilog.Events.LogEventLevel.Error,
                formatProvider: CultureInfo.InvariantCulture,
                rollingInterval: RollingInterval.Day,
                retainedFileCountLimit: 30,
                shared: true)
            .CreateLogger();
        Log.Information(
            "Starting launcher on {OperatingSystem}, {Architecture}, {Framework}",
            RuntimeInformation.OSDescription,
            RuntimeInformation.OSArchitecture,
            RuntimeInformation.FrameworkDescription);
    }

    private void RegisterGlobalErrorHandling()
    {
        DispatcherUnhandledException += (_, args) =>
        {
            var errorId = Guid.NewGuid().ToString("N")[..8].ToUpperInvariant();
            Log.Error(args.Exception, "Unhandled dispatcher exception. ErrorId={ErrorId}", errorId);
            MessageBox.Show($"Произошла ошибка. Код: {errorId}", "MyClient Launcher", MessageBoxButton.OK, MessageBoxImage.Error);
            args.Handled = true;
        };
        AppDomain.CurrentDomain.UnhandledException += (_, args) => Log.Fatal(args.ExceptionObject as Exception, "Unhandled AppDomain exception");
        TaskScheduler.UnobservedTaskException += (_, args) =>
        {
            Log.Error(args.Exception, "Unobserved task exception");
            args.SetObserved();
        };
    }

    private static void ActivateMainWindow(Window window)
    {
        if (window.WindowState == WindowState.Minimized) window.WindowState = WindowState.Normal;
        window.Show();
        window.Activate();
        window.Topmost = true;
        window.Topmost = false;
        window.Focus();
    }
}
