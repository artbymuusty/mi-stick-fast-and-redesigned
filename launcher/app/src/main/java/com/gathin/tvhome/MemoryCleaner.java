package com.gathin.tvhome;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.util.Log;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.LongConsumer;

/**
 * The Clean up pill: closes the apps waiting in the background. Since Android 14 an app may only end its own
 * processes, and the TV's process limit can only be set by the firmware, so this asks for a good part of the
 * memory for a moment and gives it back: Android closes what is not in use to make room, the least recently used first.
 * What is in use stays: the app in front, a service the user can notice, the remote's helper. An app used a moment
 * ago may stay open, and a mirroring receiver waiting in the background may close.
 * Needs no permission, so nothing has to be granted again after an update or a reinstall.
 */
final class MemoryCleaner {
    static final long FAILED = -1;
    private static final int STEP = 32 << 20, NOISE = 1 << 20;
    /** Between two steps, so Android can make room before the next one. */
    private static final long PAUSE_MS = 25;
    /** How often to wait at the lowest point for Android to close an app before giving the memory back. */
    private static final int WAITS = 12;
    private static final long LONGEST_MS = 4000, SETTLE_MS = 900;
    private static boolean busy;

    private MemoryCleaner() {}

    static boolean available() {
        return Build.VERSION.SDK_INT >= 27;
    }

    /** Memory in use and in all, in bytes. */
    static long[] usage(Context context) {
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(info);
        return new long[]{info.totalMem - info.availMem, info.totalMem};
    }

    /** The most steps to ask for: three eighths of the TV's memory. A fixed smaller amount closed apps only now and then. */
    static int steps(long totalMemory) {
        return (int) (totalMemory / 8 * 3 / STEP);
    }

    /** Below a tenth of the memory Android would go on to what is in use, such as music: no further step then. */
    static boolean low(long available, long totalMemory) {
        return available < totalMemory / 10;
    }

    /** Runs off the main thread; done gets the MB freed on the main thread, or FAILED. False while one is running. */
    static boolean run(Context context, LongConsumer done) {
        if (busy || Build.VERSION.SDK_INT < 27) return false;
        busy = true;
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            long freed = FAILED;
            try {
                long[] before = usage(app);
                press(app, steps(before[1]));
                Thread.sleep(SETTLE_MS);
                freed = Math.max(0, before[0] - usage(app)[0]) / (1024 * 1024);
            } catch (ErrnoException | InterruptedException | RuntimeException | OutOfMemoryError refused) {
                Log.w("MemoryCleaner", "not cleaned", refused);
            }
            long result = freed;
            main.post(() -> {
                busy = false;
                done.accept(result);
            });
        }, "MemoryCleaner").start();
        return true;
    }

    /** Filled with noise: the TV compresses memory it moves aside, and empty pages would take no room at all. */
    @androidx.annotation.RequiresApi(27)
    private static void press(Context context, int steps) throws ErrnoException, InterruptedException {
        byte[] noise = new byte[NOISE];
        new Random().nextBytes(noise);
        List<SharedMemory> held = new ArrayList<>();
        long until = SystemClock.elapsedRealtime() + LONGEST_MS;
        try {
            int waits = 0;
            while (held.size() < steps && waits < WAITS && SystemClock.elapsedRealtime() < until) {
                Thread.sleep(PAUSE_MS);
                long[] now = usage(context);
                if (low(now[1] - now[0], now[1])) {
                    waits++;
                    continue;
                }
                SharedMemory block = SharedMemory.create("clean", STEP);
                held.add(block);
                ByteBuffer room = block.mapReadWrite();
                try {
                    while (room.hasRemaining()) room.put(noise);
                } finally {
                    SharedMemory.unmap(room);
                }
            }
        } finally {
            for (SharedMemory block : held) block.close();
        }
    }
}
