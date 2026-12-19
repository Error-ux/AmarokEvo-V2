package deltazero.amarok.utils;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared thread pools for disk I/O, image/video thumbnail decoding, and serial work,
 * eliminating per-action raw Thread creation and UI thread stalls.
 */
public final class AppExecutors {

    private static final ExecutorService IO_EXECUTOR = Executors.newFixedThreadPool(
            Math.max(4, Runtime.getRuntime().availableProcessors()),
            new NamedThreadFactory("amarok-io-")
    );

    private static final ExecutorService DECODE_EXECUTOR = Executors.newFixedThreadPool(
            Math.max(2, Runtime.getRuntime().availableProcessors() / 2),
            new NamedThreadFactory("amarok-decode-")
    );

    private static final ExecutorService SERIAL_EXECUTOR = Executors.newSingleThreadExecutor(
            new NamedThreadFactory("amarok-serial-")
    );

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    private AppExecutors() {}

    @NonNull
    public static ExecutorService io() {
        return IO_EXECUTOR;
    }

    @NonNull
    public static ExecutorService decode() {
        return DECODE_EXECUTOR;
    }

    @NonNull
    public static ExecutorService serial() {
        return SERIAL_EXECUTOR;
    }

    @NonNull
    public static Handler mainHandler() {
        return MAIN_HANDLER;
    }

    public static void postToMain(@NonNull Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            MAIN_HANDLER.post(runnable);
        }
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final String prefix;
        private final AtomicInteger counter = new AtomicInteger(1);

        NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(@NonNull Runnable r) {
            Thread t = new Thread(r, prefix + counter.getAndIncrement());
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        }
    }
}
