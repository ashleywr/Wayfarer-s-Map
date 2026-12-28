package WayFarMap.io;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** All map diagnostics share one writer. Each open file has its own bounded queue. */
public final class AsyncLog {

    private static final ScheduledExecutorService WRITER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "WayFarMap diagnostics");
        thread.setDaemon(true);
        return thread;
    });
    private static final long LIMIT = 50L << 20;
    private static final int KEPT = 5;

    private final String name;
    private volatile Session active;

    public AsyncLog(String name) {
        this.name = name;
    }

    public synchronized File open(File directory) throws IOException {
        close();
        Files.createDirectories(directory.toPath());
        File[] old = directory.listFiles((d, n) -> n.startsWith(name + "-") && n.endsWith(".log"));
        if (old != null && old.length >= KEPT) {
            Arrays.sort(old, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (int i = 0; i <= old.length - KEPT; i++) Files.deleteIfExists(old[i].toPath());
        }
        String date = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss-SSS", Locale.ROOT).format(new Date());
        File target = File.createTempFile(name + "-" + date + "-", ".log", directory);
        Session next = new Session(new BufferedOutputStream(Files.newOutputStream(target.toPath())));
        next.timer = WRITER.scheduleWithFixedDelay(next::drain, 250, 250, TimeUnit.MILLISECONDS);
        active = next;
        return target;
    }

    public void offer(String text) {
        Session session = active;
        if (session != null && !session.closed && !session.queue.offer(text)) session.dropped.incrementAndGet();
    }

    public synchronized void close() {
        Session last = active;
        active = null;
        if (last == null) return;
        last.timer.cancel(false);
        try {
            WRITER.submit(last::finish)
                .get(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread()
                .interrupt();
        } catch (Exception failure) {
            java.util.logging.Logger.getLogger(name)
                .warning("Log is still closing: " + failure);
        }
    }

    private static final class Session {

        final ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(10000);
        final AtomicLong dropped = new AtomicLong();
        final OutputStream stream;
        volatile boolean closed;
        ScheduledFuture<?> timer;
        long bytes;

        Session(OutputStream stream) {
            this.stream = stream;
        }

        void drain() {
            if (closed) return;
            try {
                long lost = dropped.getAndSet(0);
                if (lost > 0) write("DROPPED " + lost + " lines");
                for (int n = queue.size(); n > 0 && !closed; n--) write(queue.poll());
                if (!closed) stream.flush();
            } catch (IOException e) {
                java.util.logging.Logger.getLogger(AsyncLog.class.getName())
                    .warning("Map log stopped: " + e);
                stop();
            }
        }

        void write(String text) throws IOException {
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            if (bytes + data.length + 1 > LIMIT) {
                stop();
                return;
            }
            stream.write(data);
            stream.write('\n');
            bytes += data.length + 1;
        }

        void finish() {
            drain();
            stop();
        }

        void stop() {
            if (closed) return;
            closed = true;
            timer.cancel(false);
            queue.clear();
            try {
                stream.close();
            } catch (IOException ignored) {}
        }
    }
}
