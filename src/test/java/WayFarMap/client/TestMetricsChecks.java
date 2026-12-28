package WayFarMap.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class TestMetricsChecks {

    @TempDir
    Path dir;

    private final AtomicLong millis = new AtomicLong();

    private TestMetrics recorder() throws IOException {
        return new TestMetrics(dir.toFile(), () -> millis.get() * 1_000_000L);
    }

    private Map<String, String> row(String table, int line) throws IOException {
        List<String> rows = Files.readAllLines(dir.resolve(table + ".tsv"));
        String[] header = rows.get(0)
            .split("\t");
        String[] data = rows.get(line)
            .split("\t", -1);
        assertEquals(header.length, data.length);
        Map<String, String> named = new HashMap<>();
        for (int i = 0; i < header.length; i++) named.put(header[i], data[i]);
        return named;
    }

    @Test
    void separatesWallRatesFromFrameIntervalsAndServerWork() throws IOException {
        try (TestMetrics metrics = recorder()) {
            metrics.begin("square-cave-torch");
            metrics.tickStart();
            millis.set(8);
            metrics.tickEnd();
            millis.set(10);
            metrics.frame();
            millis.set(20);
            metrics.tickStart();
            millis.set(28);
            metrics.tickEnd();
            millis.set(30);
            metrics.frame();
            millis.set(50);
            metrics.frame();
            millis.set(72);
            metrics.tickStart();
            millis.set(80);
            metrics.frame();
            millis.set(152);
            metrics.tickEnd();
            millis.set(200);
            metrics.frame();
            metrics.tickStart();
            millis.set(210);
            metrics.tickEnd();
            millis.set(250);
            metrics.end("OK");
            assertNull(metrics.failure());
        }

        Map<String, String> result = row("performance", 1);
        assertEquals("square-cave-torch", result.get("scenario"));
        assertEquals("250.0", result.get("duration_ms"));
        assertEquals("5", result.get("frames"));
        assertEquals("20.0", result.get("fps"));
        assertEquals("16.0", result.get("tps"));
        assertEquals("4", result.get("frame_intervals"));
        assertEquals("47.5", result.get("frame_avg_ms"));
        assertEquals("20.0", result.get("frame_p50_ms"));
        assertEquals("120.0", result.get("frame_p99_ms"));
        assertEquals("4", result.get("full_ticks"));
        assertEquals("26.5", result.get("mspt"));
        assertEquals("80.0", result.get("tick_p95_ms"));
        assertEquals("124.0", result.get("tick_gap_max_ms"));
        assertEquals("1", result.get("slow_frames"));
        assertEquals("1", result.get("slow_ticks"));
        assertEquals("1", result.get("slow_tick_gaps"));
        assertEquals("tick", row("lag", 1).get("kind"));
        assertEquals("tick_gap", row("lag", 2).get("kind"));
        assertEquals("frame", row("lag", 3).get("kind"));
        assertEquals("200.0", row("lag", 3).get("end_ms"));
        assertEquals(
            1,
            Files.readAllLines(dir.resolve("issues.tsv"))
                .size());
    }

    @Test
    void onlyFullTicksContributeToMsptAcrossWindows() throws Exception {
        ExecutorService server = Executors.newSingleThreadExecutor();
        try (TestMetrics metrics = recorder()) {
            metrics.begin("before");
            server.submit(metrics::tickStart)
                .get();
            metrics.frame();
            millis.set(50);
            metrics.end("timeout");
            metrics.begin("after");
            millis.set(100);
            server.submit(metrics::tickEnd)
                .get();
            millis.set(150);
            server.submit(metrics::tickStart)
                .get();
            millis.set(154);
            server.submit(metrics::tickEnd)
                .get();
            metrics.frame();
            millis.set(160);
            metrics.end("OK");
        } finally {
            server.shutdownNow();
        }

        assertEquals("NA", row("performance", 1).get("tps"));
        assertEquals("NA", row("performance", 1).get("mspt"));
        assertEquals("2", row("performance", 2).get("ticks"));
        assertEquals("1", row("performance", 2).get("full_ticks"));
        assertEquals("4.0", row("performance", 2).get("mspt"));
        assertEquals("NA", row("performance", 2).get("frame_max_ms"));
        assertTrue(
            row("issues", 2).get("message")
                .contains("server ticks"));
    }

    @Test
    void includesIdleSecondsAndPartialTailInTimeline() throws IOException {
        try (TestMetrics metrics = recorder()) {
            millis.set(37);
            metrics.begin("benchmark");
            millis.addAndGet(1000);
            metrics.frame();
            millis.addAndGet(1500);
            metrics.frame();
            metrics.end("OK");
        }
        assertEquals("37.0", row("timeline", 1).get("start_ms"));
        assertEquals("1", row("timeline", 1).get("frames"));
        assertEquals("0", row("timeline", 2).get("frames"));
        assertEquals("500.0", row("timeline", 3).get("duration_ms"));
        assertEquals("2.0", row("timeline", 3).get("fps"));
        assertEquals("1500.0", row("timeline", 3).get("frame_max_ms"));
        assertEquals("0.8", row("performance", 1).get("fps"));
    }

    @Test
    void interruptedAndResumedRunsKeepOneHeaderAndSanitizeTsv() throws IOException {
        try (TestMetrics metrics = recorder()) {
            metrics.end("ignored");
            metrics.issue("вид\t3", "ошибка\nрисования");
            metrics.begin("first");
        }
        try (TestMetrics metrics = recorder()) {
            metrics.begin("second");
            metrics.end("OK");
        }
        assertEquals("вид 3", row("issues", 1).get("scenario"));
        assertEquals("ошибка рисования", row("issues", 1).get("message"));
        assertEquals("INTERRUPTED", row("performance", 1).get("status"));
        assertEquals("NA", row("performance", 1).get("fps"));
        assertEquals("second", row("performance", 2).get("scenario"));
        assertEquals(
            3,
            Files.readAllLines(dir.resolve("performance.tsv"))
                .size());
    }

    @Test
    void longRunsBoundEventOutputButKeepExactTotalsAndPeak() throws IOException {
        try (TestMetrics metrics = recorder()) {
            metrics.begin("motion");
            metrics.frame();
            for (int i = 1; i <= 5000; i++) {
                millis.addAndGet(i == 5000 ? 150 : 60);
                metrics.frame();
            }
            metrics.end("OK");
        }
        Map<String, String> result = row("performance", 1);
        assertEquals("5000", result.get("slow_frames"));
        assertEquals("150.0", result.get("frame_max_ms"));
        assertEquals("60.0", result.get("frame_p99_ms"));
        assertEquals("3976", result.get("omitted_lag_events"));
        assertEquals(
            1025,
            Files.readAllLines(dir.resolve("lag.tsv"))
                .size());
    }

    @Test
    void failsToStartIfAnOutputCannotBeCreated() throws IOException {
        Files.createDirectory(dir.resolve("lag.tsv"));
        assertThrows(IOException.class, this::recorder);
    }
}
