using System.Threading;

namespace MyClientLauncher.App;

public sealed class SingleInstanceCoordinator : IDisposable
{
    private readonly Mutex _mutex;
    private readonly EventWaitHandle _activationEvent;
    private readonly EventWaitHandle _stopEvent = new(false, EventResetMode.ManualReset);
    private readonly Task? _listener;

    public SingleInstanceCoordinator(string applicationId)
    {
        var safeName = applicationId.Replace(' ', '.');
        _mutex = new Mutex(initiallyOwned: true, $"Local\\{safeName}.SingleInstance", out var createdNew);
        IsPrimary = createdNew;
        _activationEvent = new EventWaitHandle(false, EventResetMode.AutoReset, $"Local\\{safeName}.Activate");
        if (IsPrimary) _listener = Task.Run(Listen);
    }

    public bool IsPrimary { get; }
    public event EventHandler? ActivationRequested;

    public void SignalPrimary() => _activationEvent.Set();

    public void Dispose()
    {
        _stopEvent.Set();
        _activationEvent.Set();
        _listener?.Wait(TimeSpan.FromSeconds(2));
        if (IsPrimary) _mutex.ReleaseMutex();
        _mutex.Dispose();
        _activationEvent.Dispose();
        _stopEvent.Dispose();
    }

    private void Listen()
    {
        var handles = new WaitHandle[] { _activationEvent, _stopEvent };
        while (WaitHandle.WaitAny(handles) == 0) ActivationRequested?.Invoke(this, EventArgs.Empty);
    }
}
