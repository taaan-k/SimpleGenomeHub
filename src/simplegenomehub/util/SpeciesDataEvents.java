package simplegenomehub.util;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-process notification bus for "this species folder changed".
 * <p>
 * Result-producing features call {@link #fireChanged()} after they have finished writing
 * their files. The species tree listens and rebuilds itself; there is no polling. The bus is
 * deliberately small and has no dependency on Swing so background workers can call it.
 */
public final class SpeciesDataEvents {

    @FunctionalInterface
    public interface Listener {
        void onSpeciesDataChanged();
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private SpeciesDataEvents() {
    }

    public static void addListener(Listener listener) {
        if (listener != null) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    /** Called after a feature has written its result files. */
    public static void fireChanged() {
        for (Listener listener : LISTENERS) {
            try {
                listener.onSpeciesDataChanged();
            } catch (RuntimeException ignored) {
                // A broken listener must not break the feature that produced the result.
            }
        }
    }
}
