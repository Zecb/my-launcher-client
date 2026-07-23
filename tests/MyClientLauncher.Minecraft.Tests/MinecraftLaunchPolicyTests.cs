using MyClientLauncher.Core;
using MyClientLauncher.Minecraft;

namespace MyClientLauncher.Minecraft.Tests;

public sealed class MinecraftLaunchPolicyTests
{
    [Fact]
    public void MissingAccountBlocksLaunch()
    {
        var exception = Assert.Throws<LauncherException>(() => MinecraftLaunchPolicy.EnsureAccountCanPlay(null));
        Assert.Equal("AUTH-REQUIRED", exception.ErrorCode);
    }

    [Fact]
    public void AccountWithoutLicenseBlocksLaunch()
    {
        var account = new AuthenticatedAccount("id", "Player", "uuid", null, false);
        var exception = Assert.Throws<LauncherException>(() => MinecraftLaunchPolicy.EnsureAccountCanPlay(account));
        Assert.Equal("AUTH-NO-LICENSE", exception.ErrorCode);
    }

    [Fact]
    public void RunningProcessBlocksSecondLaunch()
    {
        var exception = Assert.Throws<LauncherException>(() => MinecraftLaunchPolicy.EnsureProcessCanStart(true));
        Assert.Equal("GAME-RUNNING", exception.ErrorCode);
    }

    [Fact]
    public void MissingJavaIsReported()
    {
        var exception = Assert.Throws<LauncherException>(() => MinecraftLaunchPolicy.SelectCompatibleJava([], 21));
        Assert.Equal("JAVA-NOT-FOUND", exception.ErrorCode);
    }

    [Fact]
    public void IncompatibleJavaIsRejected()
    {
        JavaInstallation[] installations = [new("javaw.exe", 17, "x64", "Test", false)];
        Assert.Throws<LauncherException>(() => MinecraftLaunchPolicy.SelectCompatibleJava(installations, 21));
    }

    [Fact]
    public void CompatibleJavaIsSelected()
    {
        JavaInstallation[] installations =
        [
            new("java17.exe", 17, "x64", "Test", false),
            new("java21.exe", 21, "amd64", "Test", true),
        ];
        Assert.Equal("java21.exe", MinecraftLaunchPolicy.SelectCompatibleJava(installations, 21).ExecutablePath);
    }

    [Fact]
    public void LaunchRequestKeepsRequiredAndUserArgumentsSeparate()
    {
        var account = new AuthenticatedAccount("id", "Player", "uuid", null, true);
        var request = new MinecraftLaunchRequest(
            "1.21.4", "C:\\Client", "javaw.exe", 1024, 4096, 1280, 720, false,
            ["-XX:+UseG1GC"], ["--demo-flag"], account);

        Assert.Equal(1024, request.MinimumRamMb);
        Assert.Equal(4096, request.MaximumRamMb);
        Assert.Equal(["-XX:+UseG1GC"], request.AdditionalJvmArguments);
        Assert.Equal(["--demo-flag"], request.AdditionalGameArguments);
        Assert.Same(account, request.Account);
    }
}

public sealed class MinecraftAbstractionTests
{
    [Fact]
    public async Task FakeAdapterDoesNotPerformNetworkInstallation()
    {
        IMinecraftService service = new FakeMinecraftService();
        await service.InstallAsync("1.21.4", "C:\\Temp\\Client", new Progress<UpdateProgress>(), TestContext.Current.CancellationToken);
        Assert.False(service.IsGameRunning);
    }

    private sealed class FakeMinecraftService : IMinecraftService
    {
        public bool IsGameRunning => false;

        public Task InstallAsync(string version, string clientDirectory, IProgress<UpdateProgress> progress, CancellationToken cancellationToken)
            => Task.CompletedTask;

        public Task<MinecraftProcessResult> LaunchAsync(MinecraftLaunchRequest request, IProgress<string> log, CancellationToken cancellationToken)
            => Task.FromResult(new MinecraftProcessResult(0, DateTimeOffset.UtcNow, DateTimeOffset.UtcNow));
    }
}
