package io.github.lightjunction.cage.hook;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/** One instance per process. Never store a ClipData, a mutable span, or a URI permission. */
final class LocalClipboard {
    private final Executor main;
    private final Map<Object, Runnable> listeners = new IdentityHashMap<>();
    private volatile String text;

    LocalClipboard(Executor main) {
        this.main = main;
    }

    String read() {
        return text;
    }

    void write(CharSequence value) {
        String copy = value == null ? null : value.toString();
        synchronized (this) {
            text = copy;
            for (Map.Entry<Object, Runnable> entry : listeners.entrySet()) {
                Object key = entry.getKey();
                Runnable callback = entry.getValue();
                main.execute(() -> {
                    synchronized (this) {
                        if (listeners.get(key) != callback) return;
                    }
                    callback.run();
                });
            }
        }
    }

    synchronized void listen(Object key, Runnable callback) {
        listeners.putIfAbsent(key, callback);
    }

    synchronized void remove(Object key) {
        listeners.remove(key);
    }
}
