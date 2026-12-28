package WayFarMap.client;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

/**
 * Separate measurement windows for loading and rendering each view. FPS and TPS count frame and server tick completions
 * over the entire
 * window, including stalls. Frame times use consecutive frame ends. MSPT uses only server ticks whose START
 * and END both fall inside the window. Tick spacing includes sleep and scheduler delays.
 *
 * The client detaches a window before writing it. The server only takes the short sampling lock and never
 * waits for sorting, formatting, PNG work or disk I/O. Timestamps are monotonic offsets from run_utc.
 */
final class TestMetrics implements AutoCloseable {

    private static final long SECOND = 1_000_000_000L, MS = 1_000_000L;
    private static final long SLOW_FRAME = 50 * MS, SLOW_TICK = 50 * MS, SLOW_GAP = 75 * MS;
    private static final String NA = "NA";
    private final LongSupplier clock;
    private final long origin;
    private final String run = Instant.now()
        .toString();
    private final List<BufferedWriter> tables = new ArrayList<>();
    private final BufferedWriter performance, timeline, lag, issues;
    private final Object samples = new Object();
    private Window current;
    private int sequence;
    private boolean closed;
    private String failure;

    TestMetrics(File directory) throws IOException {
        this(directory, System::nanoTime);
    }

    TestMetrics(File directory, LongSupplier clock) throws IOException {
        this.clock = clock;
        origin = clock.getAsLong();
        Files.createDirectories(directory.toPath());
        String key = "run_utc\twindow\tscenario\t";
        try {
            performance = open(
                directory,
                "performance.tsv",
                key + "status\tstart_ms\tduration_ms\tframes\tfps\tticks\ttps"
                    + "\tframe_intervals\tframe_avg_ms\tframe_p50_ms\tframe_p95_ms\tframe_p99_ms\tframe_max_ms\tslow_frames"
                    + "\tfull_ticks\tmspt\ttick_p50_ms\ttick_p95_ms\ttick_p99_ms\ttick_max_ms\tslow_ticks"
                    + "\ttick_gap_max_ms\tslow_tick_gaps\tomitted_lag_events");
            timeline = open(
                directory,
                "timeline.tsv",
                key + "start_ms\tduration_ms\tframes\tfps\tticks\ttps" + "\tframe_max_ms\ttick_max_ms");
            lag = open(directory, "lag.tsv", key + "end_ms\tkind\tduration_ms\tthreshold_ms");
            issues = open(directory, "issues.tsv", "run_utc\tscenario\tat_ms\tmessage");
        } catch (IOException | RuntimeException e) {
            close();
            throw e;
        }
    }

    private BufferedWriter open(File directory, String name, String header) throws IOException {
        Path path = directory.toPath()
            .resolve(name);
        BufferedWriter out = Files
            .newBufferedWriter(path, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        tables.add(out);
        if (Files.size(path) == 0) {
            out.write(header + "\n");
            out.flush();
        }
        return out;
    }

    synchronized void begin(String scenario) {
        if (closed) return;
        end("INTERRUPTED");
        Window window = new Window(++sequence, scenario);
        synchronized (samples) {
            window.start = now();
            current = window;
        }
    }

    void frame() {
        synchronized (samples) {
            if (current != null) current.frame(now());
        }
    }

    void tickStart() {
        synchronized (samples) {
            if (current != null) current.tickStart = now();
        }
    }

    void tickEnd() {
        synchronized (samples) {
            if (current != null) current.tick(now());
        }
    }

    synchronized void end(String status) {
        Window measured;
        long duration;
        synchronized (samples) {
            measured = current;
            if (measured == null) return;
            duration = now() - measured.start;
            current = null;
        }
        try {
            measured.write(status, duration);
            for (BufferedWriter table : tables) table.flush();
        } catch (IOException e) {
            failed(e);
        }
    }

    synchronized void issue(String scenario, String message) {
        if (closed) return;
        try {
            issues.write(run + "\t" + clean(scenario) + "\t" + ms(now()) + "\t" + clean(message) + "\n");
            issues.flush();
        } catch (IOException e) {
            failed(e);
        }
    }

    private void failed(IOException e) {
        if (failure == null) {
            failure = e.toString();
            System.err.println("[wayfarmap test] Metrics write failed: " + failure);
        }
    }

    synchronized String failure() {
        return failure;
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        end("INTERRUPTED");
        closed = true;
        for (BufferedWriter table : tables) {
            try {
                table.close();
            } catch (IOException e) {
                failed(e);
            }
        }
    }

    private long now() {
        return clock.getAsLong() - origin;
    }

    private static String clean(String value) {
        return String.valueOf(value)
            .replace('\t', ' ')
            .replace('\n', ' ')
            .replace('\r', ' ');
    }

    private static String ms(long nanos) {
        return nanos < 0 ? NA : Double.toString(Math.round(nanos / 1000.0) / 1000.0);
    }

    private static String rate(long count, long duration) {
        return duration <= 0 || count == 0 ? NA : Double.toString(Math.round(count * 1.0e12 / duration) / 1000.0);
    }

    /** Nearest-rank percentiles. On long runs a uniform reservoir bounds memory. Totals and maxima are exact. */
    private static final class Durations {

        private final long[] values = new long[4096];
        private long count, total, max = -1, slow;

        void add(long duration, long threshold) {
            total += duration;
            max = Math.max(max, duration);
            if (duration > threshold) slow++;
            count++;
            long index = count <= values.length ? count - 1
                : ThreadLocalRandom.current()
                    .nextLong(count);
            if (index < values.length) values[(int) index] = duration;
        }

        private String percentile(int n, int percent) {
            return n == 0 ? NA : ms(values[(n * percent - 1) / 100]);
        }

        String report() {
            int n = (int) Math.min(count, values.length);
            Arrays.sort(values, 0, n);
            return count + "\t"
                + (count == 0 ? NA : ms(total / count))
                + "\t"
                + percentile(n, 50)
                + "\t"
                + percentile(n, 95)
                + "\t"
                + percentile(n, 99)
                + "\t"
                + ms(max)
                + "\t"
                + slow;
        }
    }

    private static final class Period {

        long frames, ticks, frameMax = -1, tickMax = -1;

        String rates(long duration) {
            return frames + "\t" + rate(frames, duration) + "\t" + ticks + "\t" + rate(ticks, duration);
        }
    }

    private static final class Spike {

        final String kind;
        final long end, duration, threshold;

        Spike(String kind, long end, long duration, long threshold) {
            this.kind = kind;
            this.end = end;
            this.duration = duration;
            this.threshold = threshold;
        }
    }

    private final class Window {

        final String scenario, key;
        final Period totals = new Period();
        final Durations frames = new Durations(), ticks = new Durations();
        final List<Period> periods = new ArrayList<>();
        final List<Spike> spikes = new ArrayList<>();
        long start, lastFrame = -1, lastTick = -1, tickStart = -1, maxGap = -1, slowGaps, omitted;

        Window(int number, String scenario) {
            this.scenario = scenario;
            key = run + "\t" + number + "\t" + clean(scenario) + "\t";
        }

        // Include completions exactly on a second boundary in the second that just ended.
        // If a single window runs for over an hour, group the remainder in its last row.
        Period period(long now) {
            int index = (int) Math.min(3599, Math.max(0, now - start - 1) / SECOND);
            while (periods.size() <= index) periods.add(new Period());
            return periods.get(index);
        }

        void frame(long now) {
            Period second = period(now);
            second.frames++;
            totals.frames++;
            if (lastFrame >= 0) {
                long time = now - lastFrame;
                frames.add(time, SLOW_FRAME);
                second.frameMax = Math.max(second.frameMax, time);
                if (time > SLOW_FRAME) spike("frame", now, time, SLOW_FRAME);
            }
            lastFrame = now;
        }

        void tick(long now) {
            Period second = period(now);
            second.ticks++;
            totals.ticks++;
            if (tickStart >= 0) {
                long time = now - tickStart;
                ticks.add(time, SLOW_TICK);
                second.tickMax = Math.max(second.tickMax, time);
                if (time > SLOW_TICK) spike("tick", now, time, SLOW_TICK);
                tickStart = -1;
            }
            if (lastTick >= 0) {
                long gap = now - lastTick;
                maxGap = Math.max(maxGap, gap);
                if (gap > SLOW_GAP) {
                    slowGaps++;
                    spike("tick_gap", now, gap, SLOW_GAP);
                }
            }
            lastTick = now;
        }

        void spike(String kind, long now, long duration, long threshold) {
            if (spikes.size() < 1024) spikes.add(new Spike(kind, now, duration, threshold));
            else omitted++;
        }

        void write(String status, long duration) throws IOException {
            performance.write(
                key + clean(status)
                    + "\t"
                    + ms(start)
                    + "\t"
                    + ms(duration)
                    + "\t"
                    + totals.rates(duration)
                    + "\t"
                    + frames.report()
                    + "\t"
                    + ticks.report()
                    + "\t"
                    + ms(maxGap)
                    + "\t"
                    + slowGaps
                    + "\t"
                    + omitted
                    + "\n");
            period(start + duration);
            for (int i = 0; i < periods.size(); i++) {
                Period p = periods.get(i);
                long elapsed = i == periods.size() - 1 ? duration - i * SECOND : SECOND;
                timeline.write(
                    key + ms(start + i * SECOND)
                        + "\t"
                        + ms(elapsed)
                        + "\t"
                        + p.rates(elapsed)
                        + "\t"
                        + ms(p.frameMax)
                        + "\t"
                        + ms(p.tickMax)
                        + "\n");
            }
            for (Spike s : spikes) {
                lag.write(key + ms(s.end) + "\t" + s.kind + "\t" + ms(s.duration) + "\t" + ms(s.threshold) + "\n");
            }
            if (duration == 0) issue(scenario, "No elapsed measurement time");
            if (frames.count == 0) issue(scenario, "No complete frame intervals");
            if (ticks.count == 0) issue(scenario, "No complete server ticks");
            if (omitted > 0) issue(scenario, "Lag event output capped, omitted " + omitted);
        }
    }
}
