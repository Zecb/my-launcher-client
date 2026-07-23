package vurst.visual.client.modules.impl.utility.combat;

public final class RotationSession implements AutoCloseable {
    private static final Runnable NOOP = () -> { };

    private final boolean active;
    private final Runnable restore;
    private boolean closed;

    private RotationSession(boolean active, Runnable restore) {
        this.active = active;
        this.restore = restore;
    }

    public static RotationSession active() {
        return new RotationSession(true, NOOP);
    }

    public static RotationSession inactive() {
        return new RotationSession(false, NOOP);
    }

    public static RotationSession restorable(Runnable restore) {
        return new RotationSession(true, restore);
    }

    public boolean isActive() {
        return active;
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        restore.run();
    }
}
