package android.view;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Desktop Android runtime leaf: Choreographer frame callback scheduler.
 * When a Compose vsync frame pump is registered via {@link #setFramePump(Runnable)},
 * callbacks execute lockstepped inside Compose's native vsync {@code withFrameNanos};
 * otherwise falls back to a display-refresh-rate scheduler.
 */
public final class Choreographer {
    public interface FrameCallback {
        void doFrame(long frameTimeNanos);
    }

    private static final Choreographer INSTANCE = new Choreographer();
    private static final long FRAME_INTERVAL_NS = resolveFrameIntervalNanos();
    private static final ScheduledExecutorService EXECUTOR = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "desktop-choreographer");
        t.setDaemon(true);
        return t;
    });
    private static volatile Runnable framePumpWake;
    private final Map<FrameCallback, ScheduledFuture<?>> pending = new ConcurrentHashMap<>();
    private final Set<FrameCallback> pumpedCallbacks = new LinkedHashSet<>();

    private Choreographer() { }

    private static long resolveFrameIntervalNanos() {
        try {
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                int hz = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
                        .getDefaultScreenDevice()
                        .getDisplayMode()
                        .getRefreshRate();
                if (hz >= 30 && hz <= 360) {
                    return 1_000_000_000L / hz;
                }
            }
        } catch (Throwable ignored) { }
        return 1_000_000_000L / 120L;
    }

    public static Choreographer getInstance() { return INSTANCE; }

    /** Registers a host vsync wake callback (e.g. Compose withFrameNanos loop). */
    public static void setFramePump(Runnable wake) {
        framePumpWake = wake;
        if (wake != null) {
            boolean hasPending;
            synchronized (INSTANCE.pumpedCallbacks) {
                hasPending = !INSTANCE.pumpedCallbacks.isEmpty();
            }
            if (hasPending) wake.run();
        } else {
            // Drain any remaining pumped callbacks onto the fallback scheduler so nothing stalls.
            List<FrameCallback> stranded;
            synchronized (INSTANCE.pumpedCallbacks) {
                if (INSTANCE.pumpedCallbacks.isEmpty()) return;
                stranded = new ArrayList<>(INSTANCE.pumpedCallbacks);
                INSTANCE.pumpedCallbacks.clear();
            }
            for (FrameCallback cb : stranded) {
                INSTANCE.postFrameCallback(cb);
            }
        }
    }

    /** Executes all frame callbacks queued for the current vsync frame. */
    public static void dispatchPendingFrames(long frameTimeNanos) {
        List<FrameCallback> batch;
        synchronized (INSTANCE.pumpedCallbacks) {
            if (INSTANCE.pumpedCallbacks.isEmpty()) return;
            batch = new ArrayList<>(INSTANCE.pumpedCallbacks);
            INSTANCE.pumpedCallbacks.clear();
        }
        for (FrameCallback cb : batch) {
            cb.doFrame(frameTimeNanos);
        }
    }

    public void postFrameCallback(FrameCallback callback) {
        if (callback == null) return;
        Runnable wake = framePumpWake;
        if (wake != null) {
            ScheduledFuture<?> prev = pending.remove(callback);
            if (prev != null) prev.cancel(false);
            synchronized (pumpedCallbacks) {
                pumpedCallbacks.add(callback);
            }
            wake.run();
            return;
        }
        ScheduledFuture<?> future = EXECUTOR.schedule(() -> {
            pending.remove(callback);
            javax.swing.SwingUtilities.invokeLater(() -> callback.doFrame(System.nanoTime()));
        }, FRAME_INTERVAL_NS, TimeUnit.NANOSECONDS);
        ScheduledFuture<?> prev = pending.put(callback, future);
        if (prev != null) prev.cancel(false);
    }

    public void postFrameCallbackDelayed(FrameCallback callback, long delayMillis) {
        if (callback == null) return;
        ScheduledFuture<?> future = EXECUTOR.schedule(() -> {
            pending.remove(callback);
            Runnable wake = framePumpWake;
            if (wake != null) {
                synchronized (pumpedCallbacks) {
                    pumpedCallbacks.add(callback);
                }
                wake.run();
            } else {
                javax.swing.SwingUtilities.invokeLater(() -> callback.doFrame(System.nanoTime()));
            }
        }, Math.max(0L, delayMillis), TimeUnit.MILLISECONDS);
        ScheduledFuture<?> prev = pending.put(callback, future);
        if (prev != null) prev.cancel(false);
    }

    public void removeFrameCallback(FrameCallback callback) {
        if (callback == null) return;
        synchronized (pumpedCallbacks) {
            pumpedCallbacks.remove(callback);
        }
        ScheduledFuture<?> f = pending.remove(callback);
        if (f != null) f.cancel(false);
    }
}
