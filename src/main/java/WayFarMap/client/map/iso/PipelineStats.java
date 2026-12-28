package WayFarMap.client.map.iso;

import java.util.concurrent.atomic.AtomicLong;

/** Counters belonging to one pipeline, shared by its loader and builders. */
final class PipelineStats {

    final AtomicLong loaderBusy = new AtomicLong(), readNanos = new AtomicLong(), regionDecodeNanos = new AtomicLong(),
        chunkDecodeNanos = new AtomicLong(), headerNanos = new AtomicLong(), bytesRead = new AtomicLong(),
        lockWaitNanos = new AtomicLong();
    final AtomicLong regionsRead = new AtomicLong(), chunksDecoded = new AtomicLong(),
        chunksRefreshed = new AtomicLong(), headersRead = new AtomicLong(), deferred = new AtomicLong(),
        dropped = new AtomicLong(), repeatedReads = new AtomicLong(), repeatedColumns = new AtomicLong(),
        columnsBuilt = new AtomicLong();
    final AtomicLong[] built = { new AtomicLong(), new AtomicLong(), new AtomicLong() };
    long lastLine = System.nanoTime();
    long[] lastCounts = new long[4];
}
