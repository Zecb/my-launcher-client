namespace MyClientLauncher.Core;

public sealed class LauncherException : Exception
{
    public LauncherException(string code, string userMessage, Exception? innerException = null)
        : base(userMessage, innerException)
    {
        ErrorCode = code;
        UserMessage = userMessage;
    }

    public string ErrorCode { get; }
    public string UserMessage { get; }
}
