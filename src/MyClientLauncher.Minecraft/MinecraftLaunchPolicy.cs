using MyClientLauncher.Core;

namespace MyClientLauncher.Minecraft;

public static class MinecraftLaunchPolicy
{
    public static void EnsureAccountCanPlay(AuthenticatedAccount? account)
    {
        if (account is null)
            throw new LauncherException("AUTH-REQUIRED", "Перед запуском Minecraft необходимо войти в Microsoft-аккаунт.");
        if (!account.OwnsJavaEdition)
            throw new LauncherException("AUTH-NO-LICENSE", "Аккаунт не владеет Minecraft Java Edition.");
    }

    public static void EnsureProcessCanStart(bool isGameRunning)
    {
        if (isGameRunning)
            throw new LauncherException("GAME-RUNNING", "Minecraft уже запущен.");
    }

    public static JavaInstallation SelectCompatibleJava(IEnumerable<JavaInstallation> installations, int requiredMajorVersion)
        => installations.FirstOrDefault(java => java.IsCompatible && java.MajorVersion == requiredMajorVersion)
            ?? throw new LauncherException("JAVA-NOT-FOUND", $"Совместимая Java {requiredMajorVersion} не найдена.");
}
