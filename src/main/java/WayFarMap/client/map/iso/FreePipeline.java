package WayFarMap.client.map.iso;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

import WayFarMap.Config;
import WayFarMap.Log;
import WayFarMap.share.ChunkKey;

/**
 * How the free 3D view's drawings get made, for one dimension's recorded blocks: one loader thread reads and unpacks
 * whole regions (32x32 chunks), the only one touching the region files for the view; a pool of builders does all the
 * work on the unpacked blocks (the chunks' columns, the drawings up close and from afar) and never waits on the disk.
 *
 * <p>
 * The loader takes the view's plan (what to build, most urgent first), works out which regions each job needs (a
 * chunk drawn block by block reads the chunks around it, so one at a region's edge needs the next region too; a tile
 * from afar needs its chunks' columns), loads the regions in that order within a memory budget, and hands the jobs
 * that can be done to the builders, grouped by region, the most urgent region first. Builders take the next job of the
 * most urgent region themselves (one job one builder, taken atomically); a job that turns out not to be ready is put
 * back, never waited for. Unpacked chunks are shared by reference and never changed once handed out: a chunk recorded
 * again is unpacked anew and replaces the old one.
 */
final class FreePipeline {

    static final int NEAR = 0, TILE = 1, COLUMNS = 2;
    private static final int CHUNKS = 32;
    /** A chunk drawn block by block reads at most this many regions (the 3x3 chunks around it). */
    private static final int MIN_REGIONS = 4;
    /** Regions known to have no blocks kept as such at most (they cost no memory but a little bookkeeping). */
    private static final int MAX_EMPTY = 8192;
    private static final boolean LOG = Boolean.getBoolean("wayfarmap.pipelineLog");
    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory
        .getThreadMXBean();

    // ---------------------------------------------------------------- jobs

    /** A job of the plan: what to build, where, how urgent (lower first). */
    static final class Job {

        final int kind, level, x, z;
        final long priority, hash, id;

        Job(int kind, int level, int x, int z, long priority, long hash) {
            this.kind = kind;
            this.level = level;
            this.x = x;
            this.z = z;
            this.priority = priority;
            this.hash = hash;
            this.id = id(kind, level, x, z);
        }

        static long id(long kind, long level, long x, long z) {
            return kind << 61 | level << 57 | (x & 0xFFFFFFFL) << 28 | z & 0xFFFFFFFL;
        }
    }

    /** The jobs of one region (or one tile) ready to be built: taken one by one by whichever builder is free. */
    private static final class Batch {

        final long priority;
        final Job[] jobs;
        final AtomicInteger next = new AtomicInteger();

        Batch(long priority, Job[] jobs) {
            this.priority = priority;
            this.jobs = jobs;
        }
    }

    /** Does a job on a builder thread (the view's side of it). */
    interface Runner {

        /** Builds the job; {@link FreeAccess.NotReady} if something it needs isn't in memory. */
        void run(Job job, Worker worker);
    }

    // ---------------------------------------------------------------- unpacked regions

    /**
     * One version of a region's chunks, never changed once made but for unpacking: each chunk is unpacked when first
     * read, by whichever thread reads it (the builders, side by side), not the whole region by the loader alone.
     */
    final class Snapshot {

        final long[] times;
        /** The chunks unpacked so far. */
        private final ChunkBlocks[] blocks;
        /** Packed chunks retained for redecoding after memory pressure. */
        private final byte[][] blobs;
        /** Its owner's count of ints in memory; null until it has one. */
        volatile Unpacked owner;
        private final Object[] locks = new Object[16];

        Snapshot(long[] times, ChunkBlocks[] blocks, byte[][] blobs) {
            this.times = times;
            this.blocks = blocks;
            this.blobs = blobs;
            for (int i = 0; i < locks.length; i++) {
                locks[i] = new Object();
            }
        }

        /** The chunk at index {@code i}, unpacked now if it isn't yet; null if it has no blocks. */
        ChunkBlocks get(int i) {
            if (times[i] == 0) {
                return null;
            }
            ChunkBlocks b = blocks[i];
            if (b != null) {
                return b;
            }
            synchronized (locks[i & 15]) {
                b = blocks[i];
                if (b != null || blobs[i] == null) {
                    return b;
                }
                byte[] blob = blobs[i];
                int cx = (owner == null ? 0 : owner.rx << 5) + (i & 31);
                int cz = (owner == null ? 0 : owner.rz << 5) + (i >> 5);
                b = decode(blob, cx, cz, times[i]);
                Unpacked u = owner;
                if (u != null) {
                    synchronized (u) {
                        if (u.data != this || u.ints.get() < 0) return b;
                        if (b == null) {
                            account(u, -packedWeight(blob));
                        } else {
                            int weight = b.weight();
                            if (!MemoryBudget.reserveDecoded(residentInts, weight, regionBudget())) {
                                // This builder can still finish using its temporary value.
                                if (trimRequested.compareAndSet(false, true)) wake();
                                return b;
                            }
                            u.ints.addAndGet(weight);
                        }
                    }
                }
                if (b == null) blobs[i] = null;
                blocks[i] = b;
                return b;
            }
        }

        /** A copy to change (the same chunks, unpacked or not). */
        Snapshot copy(long[] newTimes) {
            synchronized (this) {
                ChunkBlocks[] b = new ChunkBlocks[blocks.length];
                byte[][] p = new byte[blobs.length][];
                for (int i = 0; i < b.length; i++) {
                    synchronized (locks[i & 15]) {
                        b[i] = blocks[i];
                        p[i] = blobs[i];
                    }
                }
                return new Snapshot(newTimes, b, p);
            }
        }

        long weight() {
            long sum = 0;
            for (int i = 0; i < blocks.length; i++) {
                sum += (blocks[i] == null ? 0 : blocks[i].weight()) + (blobs[i] == null ? 0 : packedWeight(blobs[i]));
            }
            return sum;
        }

        /** Called by the loader after excluding builders. Keep the source bytes for later. */
        long releaseDecoded(long target) {
            long freed = 0;
            for (int i = 0; i < blocks.length && freed < target; i++) {
                synchronized (locks[i & 15]) {
                    if (blocks[i] != null && blobs[i] != null) {
                        freed += blocks[i].weight();
                        blocks[i] = null;
                    }
                }
            }
            return freed;
        }

        void set(int i, byte[] blob) {
            synchronized (locks[i & 15]) {
                blocks[i] = null;
                blobs[i] = blob;
            }
        }
    }

    /** A region unpacked whole, shared by every builder. */
    static final class Unpacked {

        final int rx, rz;
        final boolean empty;
        volatile Snapshot data;
        /** Ints in memory (unpacked chunks, a quarter of the packed ones' bytes); -1 once dropped. */
        final AtomicLong ints = new AtomicLong();
        /** Builders using it now; -1 once dropped (it can't be used any more). */
        final AtomicInteger users = new AtomicInteger();
        volatile long lastUsed = System.nanoTime();

        Unpacked(int rx, int rz, boolean empty, Snapshot data) {
            this.rx = rx;
            this.rz = rz;
            this.empty = empty;
            this.data = data;
            data.owner = this;
        }

        boolean pin() {
            while (true) {
                int u = users.get();
                if (u < 0) {
                    return false;
                }
                if (users.compareAndSet(u, u + 1)) {
                    lastUsed = System.nanoTime();
                    return true;
                }
            }
        }

        void unpin() {
            users.decrementAndGet();
        }
    }

    // ---------------------------------------------------------------- the chunks' columns

    /** The chunks' columns kept, the least recently used dropped past the budget. Any thread. */
    final class Columns {

        private final LinkedHashMap<Long, FreeColumns> map = new LinkedHashMap<>(1024, 0.75f, true);
        private final ReentrantLock lock = new ReentrantLock();
        private final LinkedHashSet<Long> evictable = new LinkedHashSet<>();
        private Set<Long> protectedColumns = java.util.Collections.emptySet();
        private Set<Long> activeTiles = java.util.Collections.emptySet();

        /** The input is already sorted by distance. Reserve room for each tile and its four borders. */
        Set<Long> batch(List<long[]> wanted) {
            long cost;
            lock();
            try {
                cost = Math.max(8192L, bytes / Math.max(1, map.size()));
            } finally {
                lock.unlock();
            }
            long left = columnsBudget * 8 / 10 / cost;
            Set<Long> admitted = new LinkedHashSet<>();
            List<long[]> areas = new ArrayList<>();
            for (long[] item : wanted) {
                if (item[0] != TILE) continue;
                Job tile = new Job(
                    TILE,
                    (int) item[1],
                    (int) item[2],
                    (int) item[3],
                    item[4],
                    item.length > 5 ? item[5] : 0);
                if (doneSincePlan.contains(tile.id) || delayed(tile) || admitted.contains(tile.id)) continue;
                int chunks = FreeLod.tileChunks(tile.level);
                int needed = chunks * (chunks + 4);
                if (!admitted.isEmpty() && needed > left && !inFlight.contains(tile.id)) continue;
                left -= needed;
                admitted.add(tile.id);
                areas.add(item);
            }
            if (admitted.equals(activeTiles)) return activeTiles;
            Set<Long> required = new java.util.HashSet<>();
            for (long[] area : areas) {
                int side = FreeLod.tileChunks((int) area[1]);
                int x = (int) area[2] * side, z = (int) area[3] * side;
                for (int dz = -1; dz <= side; dz++) {
                    for (int dx = -1; dx <= side; dx++) {
                        if ((dx < 0 || dx == side) && (dz < 0 || dz == side)) continue;
                        required.add(key(x + dx, z + dz));
                    }
                }
            }
            lock();
            try {
                activeTiles = admitted;
                protectedColumns = required;
                evictable.clear();
                for (Long key : map.keySet()) {
                    if (!required.contains(key)) evictable.add(key);
                }
            } finally {
                lock.unlock();
            }
            return admitted;
        }

        private long bytes;
        /** Changes each time columns are added: tiles waiting for columns are looked at again. */
        final AtomicLong version = new AtomicLong();

        private void lock() {
            if (!lock.tryLock()) {
                long start = System.nanoTime();
                lock.lock();
                measurements.lockWaitNanos.addAndGet(System.nanoTime() - start);
            }
        }

        FreeColumns get(long key) {
            lock();
            try {
                FreeColumns value = map.get(key);
                if (value != null && evictable.remove(key)) evictable.add(key);
                return value;
            } finally {
                lock.unlock();
            }
        }

        void resize(long limit) {
            lock();
            try {
                columnsBudget = limit;
                trimColumns();
            } finally {
                lock.unlock();
            }
            changed = true;
            wake();
        }

        private void trimColumns() {
            while (bytes > columnsBudget && !map.isEmpty()) {
                // In an unusually dense tile even the active batch can exceed its estimate.
                // Keep the hard cap. The next loader pass uses the measured column size.
                Long victim = evictable.isEmpty() ? map.keySet()
                    .iterator()
                    .next()
                    : evictable.iterator()
                        .next();
                evictable.remove(victim);
                bytes -= map.remove(victim)
                    .bytes();
            }
        }

        void put(long key, FreeColumns c) {
            if (closed || !FreeBlocks.colorsReady()) return;
            lock();
            try {
                FreeColumns old = map.put(key, c);
                if (old != null) {
                    bytes -= old.bytes();
                    if (old.time == c.time) {
                        measurements.repeatedColumns.incrementAndGet();
                    }
                }
                bytes += c.bytes();
                if (!protectedColumns.contains(key)) {
                    evictable.remove(key);
                    evictable.add(key);
                }
                trimColumns();
            } finally {
                lock.unlock();
            }
            version.incrementAndGet();
            changed = true;
            // A second view of this dimension may be reading the same rebuildable files.
            if (!transientView) cache.remember((int) (key >> 32), (int) key, c);
        }

        long bytes() {
            lock();
            try {
                return bytes;
            } finally {
                lock.unlock();
            }
        }
    }

    // ---------------------------------------------------------------- state

    final BlockStore store;
    final Columns columns = new Columns();
    /** The chunks' columns on disk, for the view from afar after a restart. */
    final FreeColumnsCache cache;
    private volatile long columnsBudget;
    private final boolean transientView;
    private final Runner runner;
    private volatile boolean closed;

    private static final class Failure {

        final long revision;
        final int count;
        final long retry;

        Failure(long revision, Failure last) {
            this.revision = revision;
            count = last == null || last.revision != revision ? 1 : last.count + 1;
            retry = System.nanoTime() + (count == 1 ? 1L : count == 2 ? 10L : 60L) * 1000000000L;
        }
    }

    private final ConcurrentHashMap<Long, Failure> failures = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> unreadable = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Unpacked> resident = new ConcurrentHashMap<>();
    private final AtomicLong residentInts = new AtomicLong();
    private final AtomicBoolean trimRequested = new AtomicBoolean();
    private final AtomicInteger residentCount = new AtomicInteger();

    /** The plan as the view last gave it, and how many times it was given. */
    private volatile List<long[]> plan = new ArrayList<>();
    private final AtomicLong planVersion = new AtomicLong();
    /** Regions whose chunk lists the view asked for (it doesn't read files itself), by when asked. */
    private final Set<Long> headersWanted = ConcurrentHashMap.newKeySet();
    /** Regions the view read from (picking, the game's renderers) without them being in memory. */
    private final Set<Long> softWanted = ConcurrentHashMap.newKeySet();
    /** Jobs taken or waiting for the view to take their result: none is done twice at once. */
    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
    private volatile Batch[] ready = new Batch[0];
    private volatile int readyJobs;
    /** Jobs of the plan waiting for regions, chunk lists or columns (none ready for them yet). */
    private volatile int blockedJobs;
    /** Builders wait on it for jobs; the loader on its own for changes. */
    private final Object signal = new Object(), loaderSignal = new Object();
    private volatile boolean changed = true;

    private Thread loader;
    private final List<Worker> workers = new ArrayList<>();

    /** A tile's columns as last looked at: which are missing, worked out again once columns are added. */
    private static final class TileWait {

        long columnsVersion = -1, planVersion = -1;
        long checked;
        int[] missing = new int[0];
        boolean headersMissing;
    }

    private final Map<Long, TileWait> tileWaits = new HashMap<>();

    FreePipeline(BlockStore store, Runner runner, long columnsBudget) {
        this(store, runner, columnsBudget, false);
    }

    FreePipeline(BlockStore store, Runner runner, long columnsBudget, boolean transientView) {
        this.transientView = transientView;
        this.store = store;
        this.runner = runner;
        this.columnsBudget = columnsBudget;
        this.cache = new FreeColumnsCache(
            new java.io.File(
                store.directory()
                    .getParentFile(),
                "columns"));
    }

    static long key(int x, int z) {
        return ChunkKey.of(x, z);
    }

    static long regionBudget() {
        return MemoryBudget.share(MemoryBudget.regionBudget());
    }

    /** Regions unpacked at once at most: the setting, or as many as the budget holds of typical ones. */
    static int regionLimit() {
        return Config.isoRegionsMax.get() > 0 ? Math.max(MIN_REGIONS, Config.isoRegionsMax.get()) : 24;
    }

    /** Builder threads: {@code -Dwayfarmap.workers}, the setting, or all cores but two (at least one). */
    static int workerCount() {
        int forced = Integer.getInteger("wayfarmap.workers", 0);
        if (forced > 0) {
            return forced;
        }
        if (Config.isoWorkers.get() > 0) {
            return Config.isoWorkers.get();
        }
        return Math.max(
            1,
            Runtime.getRuntime()
                .availableProcessors() - 2);
    }

    // ---------------------------------------------------------------- the view's side (render thread)

    void start(int workerCount) {
        loader = new Thread(() -> {
            try {
                load();
            } finally {
                cache.releaseLoader();
            }
        }, "WayFarMap 3D loader");
        loader.setDaemon(true);
        loader.setPriority(Thread.MIN_PRIORITY + 2);
        loader.start();
        setWorkers(workerCount);
    }

    /** Changes the number of builders (the old ones finish their job and stop). */
    synchronized void setWorkers(int count) {
        count = Math.max(1, count);
        while (workers.size() > count) {
            Worker w = workers.remove(workers.size() - 1);
            w.stop = true;
        }
        while (workers.size() < count) {
            Worker w = new Worker(workers.size() + 1);
            workers.add(w);
            w.thread.start();
        }
        wakeWorkers();
        Log.LOGGER.info("Free 3D view: {} builder threads, one loader", count);
    }

    synchronized int workers() {
        return workers.size();
    }

    /** Stops every thread; what they were doing is thrown away (world left, dimension changed). */
    synchronized void close() {
        closed = true;
        for (Worker w : workers) {
            w.stop = true;
        }
        workers.clear();
        wake();
        wakeWorkers();
        resident.clear();
        residentInts.set(0);
        trimRequested.set(false);
        residentCount.set(0);
    }

    /** The jobs wanted now, most urgent first: {kind, level, x, z, priority[, hash]}. */
    void setPlan(List<long[]> wanted) {
        doneSincePlan.clear();
        plan = wanted;
        planVersion.incrementAndGet();
        changed = true;
        wake();
    }

    /** The view is done with a job's result: it may be built again. */
    void done(long jobId) {
        // Not built again for the plan made before its result was taken (a frame can take long): the next plan
        // asks for it again if it is still wanted.
        doneSincePlan.add(jobId);
        inFlight.remove(jobId);
        if ((jobId >>> 61) == TILE) {
            changed = true;
            wake();
        }
    }

    /** Jobs whose results the view took since the plan was made. */
    private final Set<Long> doneSincePlan = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Asks for the chunk list of a region the view wants to look at. */
    void wantHeader(int rx, int rz) {
        if (headersWanted.add(key(rx, rz))) {
            changed = true;
            wake();
        }
    }

    int backlog() {
        return plan.size() + inFlight.size();
    }

    boolean idle() {
        return readyJobs == 0 && inFlight.isEmpty();
    }

    /** Wakes the builders (jobs handed out, stopping). */
    private void wakeWorkers() {
        synchronized (signal) {
            signal.notifyAll();
        }
    }

    /** Wakes the loader (something changed). */
    private void wake() {
        changed = true;
        synchronized (loaderSignal) {
            loaderSignal.notifyAll();
        }
    }

    // ---------------------------------------------------------------- reading the unpacked chunks

    /** Builders: the regions in memory only; a chunk elsewhere is {@link FreeAccess#NOT_LOADED}. */
    final FreeAccess.Source unpacked = new FreeAccess.Source() {

        @Override
        public ChunkBlocks chunk(int cx, int cz) {
            Unpacked u = resident.get(key(cx >> 5, cz >> 5));
            if (u == null) {
                return FreeAccess.NOT_LOADED;
            }
            Snapshot d = u.data;
            int i = (cz & 31) * CHUNKS + (cx & 31);
            return d.get(i);
        }

        @Override
        public long time(int cx, int cz) {
            Unpacked u = resident.get(key(cx >> 5, cz >> 5));
            if (u == null) {
                return -1;
            }
            long time = u.data.times[(cz & 31) * CHUNKS + (cx & 31)];
            return failedAt(cx, cz, time) ? 0 : time;
        }
    };

    /**
     * The render thread (picking, the game's renderers): the regions in memory, else chunks the store has unpacked;
     * never reads a file. A chunk not found is asked for and reads as nothing meanwhile.
     */
    final FreeAccess.Source inMemory = new FreeAccess.Source() {

        @Override
        public ChunkBlocks chunk(int cx, int cz) {
            ChunkBlocks blocks = unpacked.chunk(cx, cz);
            if (blocks != FreeAccess.NOT_LOADED) {
                return blocks;
            }
            long time = visibleTime(cx, cz);
            if (time == 0) {
                return null;
            }
            if (time > 0) {
                ChunkBlocks cached = store.chunkIfUnpacked(cx, cz);
                if (cached != null) {
                    return cached;
                }
            }
            if (softWanted.add(key(cx >> 5, cz >> 5))) {
                changed = true;
                wake();
            }
            return FreeAccess.NOT_LOADED;
        }

        @Override
        public long time(int cx, int cz) {
            long time = unpacked.time(cx, cz);
            return time >= 0 ? time : visibleTime(cx, cz);
        }
    };

    /** Pins the regions of the chunks around one (3x3); null if one isn't in memory (none stays pinned). */
    private Unpacked[] pinAround(int cx, int cz) {
        Unpacked[] pinned = new Unpacked[MIN_REGIONS];
        int n = 0;
        for (int rz = (cz - 1) >> 5; rz <= (cz + 1) >> 5; rz++) {
            for (int rx = (cx - 1) >> 5; rx <= (cx + 1) >> 5; rx++) {
                Unpacked u = resident.get(key(rx, rz));
                if (u == null || !u.pin()) {
                    for (int i = 0; i < n; i++) {
                        pinned[i].unpin();
                    }
                    return null;
                }
                pinned[n++] = u;
            }
        }
        return Arrays.copyOf(pinned, n);
    }

    /** A chunk's columns made from its unpacked region if it is in memory (a tile missing them); else null. */
    FreeColumns columnsNow(Worker worker, int cx, int cz) {
        Unpacked[] pins = pinAround(cx, cz);
        if (pins == null) {
            return null;
        }
        try {
            long time = worker.access.time(cx, cz);
            if (time <= 0) {
                return null;
            }
            FreeColumns c = columns.get(key(cx, cz));
            if (c != null && c.time == time) {
                return c;
            }
            worker.access.limit(48);
            ChunkBlocks blocks = worker.access.chunk(cx, cz);
            if (blocks == null) {
                return null;
            }
            c = FreeColumns.build(worker.access, blocks, cx, cz, time);
            columns.put(key(cx, cz), c);
            measurements.columnsBuilt.incrementAndGet();
            return c;
        } finally {
            for (Unpacked u : pins) {
                u.unpin();
            }
        }
    }

    // ---------------------------------------------------------------- the builders

    /** A builder thread and what it keeps between jobs. */
    final class Worker {

        final int number;
        final Thread thread;
        volatile boolean stop;
        final FreeAccess access = new FreeAccess(store, unpacked, true);
        final FreeMesher mesher = new FreeMesher(access);
        final FreeLod lod = new FreeLod();
        final AtomicLong busyNanos = new AtomicLong(), idleNoWork = new AtomicLong(), idleWaiting = new AtomicLong();
        final AtomicLong jobs = new AtomicLong();
        /** Processor time of the thread while busy, nanos (where the JVM measures it). */
        final AtomicLong cpuNanos = new AtomicLong();

        Worker(int number) {
            this.number = number;
            thread = new Thread(() -> {
                try {
                    work();
                } finally {
                    cache.releaseBuilder();
                }
            }, "WayFarMap 3D builder " + number);
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY + 1);
        }

        private void work() {
            while (!stop && !closed) {
                Job job = take(this);
                if (job == null) {
                    continue;
                }
                long start = System.nanoTime();
                long cpuStart = CPU.isCurrentThreadCpuTimeSupported() ? CPU.getCurrentThreadCpuTime() : 0;
                Unpacked[] pins = null;
                boolean finished = false;
                try {
                    if (job.kind != TILE) {
                        pins = pinAround(job.x, job.z);
                        if (pins == null) {
                            throw new FreeAccess.NotReady(job.x, job.z);
                        }
                    }
                    access.forget();
                    runner.run(job, this);
                    failures.remove(job.id);
                    finished = true;
                    jobs.incrementAndGet();
                    measurements.built[job.kind].incrementAndGet();
                } catch (FreeAccess.NotReady e) {
                    measurements.deferred.incrementAndGet();
                    inFlight.remove(job.id);
                    changed = true;
                    wake();
                } catch (Throwable t) {
                    Failure failure = new Failure(revision(job), failures.get(job.id));
                    failures.put(job.id, failure);
                    if (failure.count == 1) {
                        Log.LOGGER.warn("Free 3D view: building {} {} {} failed", job.kind, job.x, job.z, t);
                    }
                    inFlight.remove(job.id);
                } finally {
                    if (pins != null) {
                        for (Unpacked u : pins) {
                            u.unpin();
                        }
                        if (residentInts.get() * 4 > regionBudget()) wake();
                    }
                    access.forget();
                    if (finished && job.kind == COLUMNS) {
                        inFlight.remove(job.id);
                    }
                    busyNanos.addAndGet(System.nanoTime() - start);
                    if (cpuStart > 0) {
                        cpuNanos.addAndGet(CPU.getCurrentThreadCpuTime() - cpuStart);
                    }
                }
            }
        }
    }

    /** The next job of the most urgent region; waits (counted as idle) if there is none. Builder threads. */
    private long revision(Job job) {
        return job.kind == TILE ? job.hash : store.timeIfKnown(job.x, job.z);
    }

    private boolean delayed(Job job) {
        if (failures.isEmpty()) return false;
        Failure failure = failures.get(job.id);
        if (failure == null) return false;
        if (failure.revision != revision(job)) {
            failures.remove(job.id, failure);
            return false;
        }
        return failure.count >= 3 || System.nanoTime() - failure.retry < 0;
    }

    private Job take(Worker worker) {
        Batch[] batches = ready;
        for (Batch batch : batches) {
            while (true) {
                int i = batch.next.getAndIncrement();
                if (i >= batch.jobs.length) {
                    break;
                }
                Job job = batch.jobs[i];
                if (!delayed(job) && inFlight.add(job.id)) {
                    return job;
                }
            }
        }
        long start = System.nanoTime();
        boolean waiting = blockedJobs > 0;
        synchronized (signal) {
            if (ready == batches && !worker.stop && !closed) {
                try {
                    signal.wait(50);
                } catch (InterruptedException e) {
                    worker.stop = true;
                }
            }
        }
        (waiting ? worker.idleWaiting : worker.idleNoWork).addAndGet(System.nanoTime() - start);
        return null;
    }

    // ---------------------------------------------------------------- the loader

    private void load() {
        long lastLog = System.nanoTime();
        int pass = 0;
        while (!closed) {
            long start = System.nanoTime();
            try {
                if (changed) {
                    changed = false;
                    loadHeaders(start + 20_000_000L);
                    refresh(pass++ % 10 == 0);
                    List<long[]> wanted = plan;
                    List<Long> regions = new ArrayList<>();
                    Map<Long, Long> regionPriority = new HashMap<>();
                    publish(wanted, regions, regionPriority);
                    trim(regionPriority);
                    cache.write(false);
                    if (loadNext(regions, regionPriority)) {
                        // Its jobs at once; the next region is read while they are built.
                        changed = true;
                    }
                }
            } catch (Throwable t) {
                Log.LOGGER.warn("Free 3D view: loader failed", t);
            }
            measurements.loaderBusy.addAndGet(System.nanoTime() - start);
            if (LOG && System.nanoTime() - lastLog > 5_000_000_000L) {
                lastLog = System.nanoTime();
                Log.LOGGER.info("Free 3D view: {}", line());
            }
            if (!closed) {
                synchronized (loaderSignal) {
                    if (!changed && !closed) {
                        try {
                            loaderSignal.wait(100);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
                // Now and then anyway (chunks recorded meanwhile); and not more often than every few ms, so the many
                // small changes (columns made) are looked at together.
                changed = true;
                long rest = 4_000_000L - (System.nanoTime() - start);
                if (rest > 0) {
                    try {
                        Thread.sleep(rest / 1_000_000L, (int) (rest % 1_000_000L));
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }
        // Left (world, dimension): what was made is kept.
        cache.write(true);
    }

    /** Reads the chunk lists asked for, until the deadline. */
    private void loadHeaders(long deadline) {
        Iterator<Long> it = headersWanted.iterator();
        while (it.hasNext() && System.nanoTime() < deadline) {
            long k = it.next();
            it.remove();
            int rx = (int) (k >> 32), rz = (int) k;
            if (!store.headerKnown(rx, rz)) {
                long start = System.nanoTime();
                store.loadHeader(rx, rz);
                measurements.headerNanos.addAndGet(System.nanoTime() - start);
                measurements.headersRead.incrementAndGet();
            }
        }
        if (!headersWanted.isEmpty()) {
            changed = true;
        }
    }

    /** Unpacks again the chunks recorded since their region was unpacked; forgets empty regions that got blocks. */
    private void refresh(boolean empties) {
        for (Unpacked u : resident.values()) {
            if (u.empty) {
                if (empties && store.anyInRegion(u.rx, u.rz)) {
                    drop(u);
                }
                continue;
            }
            Snapshot d = u.data;
            long[] times = null;
            Snapshot fresh = null;
            for (int i = 0; i < CHUNKS * CHUNKS; i++) {
                int cx = (u.rx << 5) + (i & 31), cz = (u.rz << 5) + (i >> 5);
                long now = store.timeIfKnown(cx, cz);
                if (now < 0 || now == d.times[i]) {
                    continue;
                }
                if (fresh == null) {
                    times = d.times.clone();
                    fresh = d.copy(times);
                }
                Object[] got = store.chunkBlob(cx, cz);
                long time = (Long) got[0];
                byte[] blob = (byte[]) got[1];
                times[i] = blob == null ? 0 : time;
                fresh.set(i, blob);
                measurements.chunksRefreshed.incrementAndGet();
            }
            if (fresh != null) {
                long size = fresh.weight();
                synchronized (u) {
                    fresh.owner = u;
                    u.data = fresh;
                    residentInts.addAndGet(size - u.ints.getAndSet(size));
                }
            }
        }
    }

    /**
     * Works out what each job of the plan needs, hands the ones that can be done to the builders (grouped by
     * region, most urgent first), and lists the regions still needed, most urgent first.
     */
    private void publish(List<long[]> wanted, List<Long> regions, Map<Long, Long> regionPriority) {
        Map<Long, List<Job>> byRegion = new LinkedHashMap<>();
        List<Batch> tiles = new ArrayList<>();
        Set<Long> seen = new java.util.HashSet<>();
        int blocked = 0;
        long now = System.nanoTime();
        long version = planVersion.get();
        Set<Long> admitted = columns.batch(wanted);
        Set<Long> tilesNow = new java.util.HashSet<>();
        for (long[] w : wanted) {
            Job job = new Job((int) w[0], (int) w[1], (int) w[2], (int) w[3], w[4], w.length > 5 ? w[5] : 0);
            if (!seen.add(job.id) || inFlight.contains(job.id) || doneSincePlan.contains(job.id) || delayed(job)) {
                continue;
            }
            if (job.kind == TILE) {
                if (!admitted.contains(job.id)) {
                    blocked++;
                    continue;
                }
                tilesNow.add(job.id);
                if (!tileReady(job, now, version, seen, byRegion, regions, regionPriority)) {
                    blocked++;
                    continue;
                }
                tiles.add(new Batch(job.priority, new Job[] { job }));
                continue;
            }
            if (job.kind == COLUMNS && (hasColumns(job.x, job.z) || inFlight.contains(Job.id(NEAR, 0, job.x, job.z)))) {
                // Made, or being made with the chunk's drawing.
                continue;
            }
            if (!chunkReady(job, byRegion, regions, regionPriority)) {
                blocked++;
            }
        }
        tileWaits.keySet()
            .retainAll(tilesNow);
        // Regions the view read from without them in memory: after all the rest.
        for (Iterator<Long> it = softWanted.iterator(); it.hasNext();) {
            long k = it.next();
            it.remove();
            if (!resident.containsKey(k) && !regionPriority.containsKey(k)) {
                regions.add(k);
                regionPriority.put(k, Long.MAX_VALUE / 2);
            }
        }
        List<Batch> batches = new ArrayList<>(tiles);
        int count = tiles.size();
        for (List<Job> jobs : byRegion.values()) {
            batches.add(new Batch(jobs.get(0).priority, jobs.toArray(new Job[0])));
            count += jobs.size();
        }
        batches.sort((a, b) -> Long.compare(a.priority, b.priority));
        blockedJobs = blocked;
        readyJobs = count;
        ready = batches.toArray(new Batch[0]);
        if (!batches.isEmpty()) {
            wakeWorkers();
        }
    }

    private boolean hasColumns(int cx, int cz) {
        long time = visibleTime(cx, cz);
        if (time <= 0) {
            return time == 0;
        }
        FreeColumns c = columns.get(key(cx, cz));
        return c != null && c.time == time;
    }

    /**
     * A job on one chunk (drawn block by block, or its columns): ready if the regions of the chunks around it are in
     * memory; else they are wanted (their chunk lists first).
     */
    private boolean chunkReady(Job job, Map<Long, List<Job>> byRegion, List<Long> regions,
        Map<Long, Long> regionPriority) {
        boolean ready = true;
        for (int rz = (job.z - 1) >> 5; rz <= (job.z + 1) >> 5; rz++) {
            for (int rx = (job.x - 1) >> 5; rx <= (job.x + 1) >> 5; rx++) {
                if (!regionThere(rx, rz, job.priority, regions, regionPriority)) {
                    ready = false;
                }
            }
        }
        if (ready) {
            byRegion.computeIfAbsent(key(job.x >> 5, job.z >> 5), k -> new ArrayList<>())
                .add(job);
        }
        return ready;
    }

    /** Whether the region is in memory (or known to have no blocks); if not, it is wanted. */
    private boolean regionThere(int rx, int rz, long priority, List<Long> regions, Map<Long, Long> regionPriority) {
        long k = key(rx, rz);
        Unpacked u = resident.get(k);
        if (u != null) {
            // Wanted still: kept before regions no job needs when room is made.
            if (!u.empty) {
                Long had = regionPriority.get(k);
                if (had == null || priority < had) {
                    regionPriority.put(k, priority);
                }
            }
            return true;
        }
        if (!store.headerKnown(rx, rz)) {
            headersWanted.add(k);
            changed = true;
            return false;
        }
        if (!store.anyInRegion(rx, rz)) {
            // No blocks there: nothing to read, no memory taken.
            if (resident.size() > MAX_EMPTY + residentCount.get()) {
                resident.values()
                    .removeIf(e -> e.empty);
            }
            resident.put(
                k,
                new Unpacked(
                    rx,
                    rz,
                    true,
                    new Snapshot(
                        new long[CHUNKS * CHUNKS],
                        new ChunkBlocks[CHUNKS * CHUNKS],
                        new byte[CHUNKS * CHUNKS][])));
            return true;
        }
        Long had = regionPriority.get(k);
        if (had == null) {
            regions.add(k);
            regionPriority.put(k, priority);
        } else if (priority < had) {
            regionPriority.put(k, priority);
        }
        return false;
    }

    /**
     * A tile from afar: ready once the columns of its chunks and of the ring around it are made as they are now;
     * the missing ones become jobs (as urgent as the tile). Looked at again only once columns were added.
     */
    private boolean tileReady(Job job, long now, long version, Set<Long> seen, Map<Long, List<Job>> byRegion,
        List<Long> regions, Map<Long, Long> regionPriority) {
        TileWait wait = tileWaits.computeIfAbsent(job.id, k -> new TileWait());
        long columnsVersion = columns.version.get();
        boolean recheck = wait.columnsVersion != columnsVersion
            && (now - wait.checked > 100_000_000L || wait.missing.length < 64 || wait.planVersion != version);
        if (wait.columnsVersion < 0 || recheck || wait.headersMissing) {
            wait.columnsVersion = columnsVersion;
            wait.planVersion = version;
            wait.checked = now;
            wait.headersMissing = false;
            int chunks = FreeLod.tileChunks(job.level);
            int cx0 = job.x * chunks - 1, cz0 = job.z * chunks - 1, side = chunks + 2;
            int[] missing = new int[64];
            int count = 0;
            for (int rz = cz0 >> 5; rz <= (cz0 + side - 1) >> 5; rz++) {
                for (int rx = cx0 >> 5; rx <= (cx0 + side - 1) >> 5; rx++) {
                    if (!store.headerKnown(rx, rz)) {
                        headersWanted.add(key(rx, rz));
                        changed = true;
                        wait.headersMissing = true;
                        continue;
                    }
                    if (!store.anyInRegion(rx, rz)) {
                        continue;
                    }
                    int x0 = Math.max(cx0, rx << 5), x1 = Math.min(cx0 + side - 1, (rx << 5) + 31);
                    int z0 = Math.max(cz0, rz << 5), z1 = Math.min(cz0 + side - 1, (rz << 5) + 31);
                    for (int cz = z0; cz <= z1; cz++) {
                        for (int cx = x0; cx <= x1; cx++) {
                            // The ring: only the sides of the tile are read, not its corners.
                            boolean outX = cx == cx0 || cx == cx0 + side - 1, outZ = cz == cz0 || cz == cz0 + side - 1;
                            if (outX && outZ || hasColumns(cx, cz)) {
                                continue;
                            }
                            if (count + 2 > missing.length) {
                                missing = Arrays.copyOf(missing, missing.length * 2);
                            }
                            missing[count++] = cx;
                            missing[count++] = cz;
                        }
                    }
                }
            }
            wait.missing = Arrays.copyOf(missing, count);
        }
        if (wait.headersMissing) {
            return false;
        }
        boolean all = true;
        for (int i = 0; i < wait.missing.length; i += 2) {
            int cx = wait.missing[i], cz = wait.missing[i + 1];
            if (hasColumns(cx, cz)) {
                continue;
            }
            long time = visibleTime(cx, cz);
            if (time > 0) {
                // As made in an earlier game from the chunk as it is now: no need to unpack its region.
                FreeColumns kept = cache.get(cx, cz, time);
                if (kept != null) {
                    columns.put(key(cx, cz), kept);
                    continue;
                }
            }
            all = false;
            Job columnsJob = new Job(COLUMNS, 0, cx, cz, job.priority, 0);
            if (seen.add(columnsJob.id) && !inFlight.contains(columnsJob.id) && !delayed(columnsJob)) {
                chunkReady(columnsJob, byRegion, regions, regionPriority);
            }
        }
        return all;
    }

    /**
     * Unpacks the most urgent region wanted, making room first (regions no job wants, then the least urgent; never
     * one in use, never below what one job needs). False if none was unpacked.
     */
    private boolean loadNext(List<Long> regions, Map<Long, Long> regionPriority) {
        for (long k : regions) {
            if (resident.containsKey(k)) {
                continue;
            }
            long priority = regionPriority.get(k);
            long budget = regionBudget();
            int limit = regionLimit();
            while (residentCount.get() >= MIN_REGIONS
                && (residentCount.get() >= limit || residentInts.get() * 4 >= budget)) {
                Unpacked victim = null;
                long victimPriority = Long.MIN_VALUE;
                for (Unpacked u : resident.values()) {
                    if (u.empty || u.users.get() != 0) {
                        continue;
                    }
                    Long p = regionPriority.get(key(u.rx, u.rz));
                    long up = p == null ? Long.MAX_VALUE : p;
                    if (up <= priority) {
                        continue;
                    }
                    if (victim == null || up > victimPriority || up == victimPriority && u.lastUsed < victim.lastUsed) {
                        victim = u;
                        victimPriority = up;
                    }
                }
                if (victim == null || !drop(victim)) {
                    // All in use or more urgent: looked at again shortly, once builders are done with one.
                    return false;
                }
            }
            unpack((int) (k >> 32), (int) k);
            return true;
        }
        return false;
    }

    private static long packedWeight(byte[] bytes) {
        return (bytes.length + 3L) / Integer.BYTES;
    }

    private void account(Unpacked u, long change) {
        u.ints.addAndGet(change);
        residentInts.addAndGet(change);
    }

    private void trim(Map<Long, Long> priority) {
        long limit = regionBudget() / 4;
        if (!trimRequested.getAndSet(false) && residentInts.get() <= limit) {
            return;
        }
        long target = limit * 9 / 10;
        List<Unpacked> candidates = new ArrayList<>(resident.values());
        candidates.removeIf(u -> u.empty || u.users.get() != 0);
        candidates.sort((a, b) -> {
            int order = Long.compare(
                priority.getOrDefault(key(b.rx, b.rz), Long.MAX_VALUE),
                priority.getOrDefault(key(a.rx, a.rz), Long.MAX_VALUE));
            return order != 0 ? order : Long.compare(a.lastUsed, b.lastUsed);
        });
        for (Unpacked u : candidates) {
            if (residentInts.get() <= target) {
                break;
            }
            if (residentCount.get() > MIN_REGIONS && !priority.containsKey(key(u.rx, u.rz)) && drop(u)) {
                continue;
            }
            if (u.users.compareAndSet(0, -2)) {
                try {
                    account(u, -u.data.releaseDecoded(residentInts.get() - target));
                } finally {
                    u.users.set(0);
                }
            }
        }
    }

    private boolean drop(Unpacked u) {
        if (!u.users.compareAndSet(0, -1)) {
            return false;
        }
        resident.remove(key(u.rx, u.rz), u);
        if (!u.empty) {
            synchronized (u) {
                residentInts.addAndGet(-u.ints.getAndSet(-1));
            }
            residentCount.decrementAndGet();
            measurements.dropped.incrementAndGet();
        }
        return true;
    }

    /**
     * Reads a region whole and hands it to the builders; its chunks are unpacked as they are read, by the builders side
     * by side (unpacking them all here, one after the other, kept the builders waiting most of the time).
     */
    private void unpack(int rx, int rz) {
        BlockStore.RegionBlobs got = store.regionBlobs(rx, rz);
        long[] times = got.times.clone();
        byte[][] blobs = new byte[CHUNKS * CHUNKS][];
        long ints = 0;
        int count = 0;
        for (int i = 0; i < blobs.length; i++) {
            if (times[i] == 0) {
                continue;
            }
            blobs[i] = got.blobs[i];
            if (blobs[i] == null) {
                times[i] = 0;
                continue;
            }
            ints += packedWeight(blobs[i]);
            count++;
        }
        Unpacked u = new Unpacked(rx, rz, false, new Snapshot(times, new ChunkBlocks[CHUNKS * CHUNKS], blobs));
        u.ints.set(ints);
        long k = key(rx, rz);
        residentInts.addAndGet(ints);
        resident.put(k, u);
        residentCount.incrementAndGet();
        measurements.regionsRead.incrementAndGet();
        measurements.readNanos.addAndGet(got.readNanos);
        measurements.bytesRead.addAndGet(got.bytes);
        long hash = Arrays.hashCode(times);
        Long before = readBefore.put(k, hash);
        if (before != null && before == hash) {
            measurements.repeatedReads.incrementAndGet();
        }
        if (readBefore.size() > 65536) {
            readBefore.clear();
        }
        IsoLog.log(
            String.format(
                "PIPELINE_UNPACK r.%d.%d chunks=%d read=%.1fms mb=%.1f (packed) resident=%d/%.0fMB",
                rx,
                rz,
                count,
                got.readNanos / 1e6,
                ints * 4 / 1048576.0,
                residentCount.get(),
                residentInts.get() * 4 / 1048576.0));
    }

    private final Map<Long, Long> readBefore = new HashMap<>();

    private boolean failedAt(int cx, int cz, long time) {
        if (unreadable.isEmpty()) return false;
        Long failed = unreadable.get(key(cx, cz));
        return failed != null && failed == time;
    }

    long visibleTime(int cx, int cz) {
        long time = store.timeIfKnown(cx, cz);
        if (time < 0 || unreadable.isEmpty()) return time;
        long key = key(cx, cz);
        Long failed = unreadable.get(key);
        if (failed == null) return time;
        if (failed == time) return 0;
        unreadable.remove(key, failed);
        return time;
    }

    private ChunkBlocks decode(byte[] blob, int cx, int cz, long time) {
        if (blob == null || failedAt(cx, cz, time)) {
            return null;
        }
        long start = System.nanoTime();
        try {
            ChunkBlocks blocks = ChunkBlocks.decode(blob);
            measurements.chunksDecoded.incrementAndGet();
            return blocks;
        } catch (IOException | RuntimeException e) {
            if (store.timeIfKnown(cx, cz) == time) {
                Long previous = unreadable.put(key(cx, cz), time);
                if (previous == null || previous != time) {
                    Log.LOGGER.warn("Could not decode 3D chunk " + cx + ", " + cz, e);
                }
                changed = true;
                wake();
            }
            return null;
        } finally {
            measurements.chunkDecodeNanos.addAndGet(System.nanoTime() - start);
        }
    }

    // ---------------------------------------------------------------- measures

    private final PipelineStats measurements = new PipelineStats();

    /** Totals since the start: {regions read, chunks unpacked, chunks drawn block by block, columns, tiles}. */
    long[] totals() {
        return new long[] { measurements.regionsRead.get(), measurements.chunksDecoded.get(),
            measurements.built[NEAR].get(), measurements.built[COLUMNS].get() + measurements.columnsBuilt.get(),
            measurements.built[TILE].get() };
    }

    /** Builder time: {busy, idle with nothing to do, idle waiting for data, processor time busy}, all builders. */
    synchronized long[] workerNanos() {
        long[] out = new long[4];
        for (Worker w : workers) {
            out[0] += w.busyNanos.get();
            out[1] += w.idleNoWork.get();
            out[2] += w.idleWaiting.get();
            out[3] += w.cpuNanos.get();
        }
        return out;
    }

    /** Nanos the JVM spent collecting garbage so far. */
    static long gcNanos() {
        long ms = 0;
        for (java.lang.management.GarbageCollectorMXBean gc : java.lang.management.ManagementFactory
            .getGarbageCollectorMXBeans()) {
            ms += Math.max(0, gc.getCollectionTime());
        }
        return ms * 1_000_000L;
    }

    /** How it goes, for the log: rates since the last line, totals, each builder's share of time busy. */
    synchronized String line() {
        long now = System.nanoTime();
        double seconds = Math.max(1e-3, (now - measurements.lastLine) / 1e9);
        long[] counts = { measurements.chunksDecoded.get(),
            measurements.built[COLUMNS].get() + measurements.columnsBuilt.get(), measurements.built[NEAR].get(),
            measurements.built[TILE].get() };
        StringBuilder b = new StringBuilder();
        b.append(
            String.format(
                "unpacked %.0f/s, columns %.0f/s, near %.0f/s, tiles %.0f/s | regions read %d (%.1f MB, read %.0f ms,"
                    + " unpack %.0f ms, %.2f ms/chunk), headers %d (%.0f ms), refreshed %d, dropped %d | resident %d"
                    + " regions %.0f MB, columns %.0f MB, heap %d MB | ready %d, blocked %d, in flight %d, plan %d,"
                    + " deferred %d | repeats: reads %d, columns %d | columns on disk: read %d (%d files, %.0f ms),"
                    + " written %d (%d files, %.0f ms) | loader busy %.0f ms, lock wait %.1f ms |",
                (counts[0] - measurements.lastCounts[0]) / seconds,
                (counts[1] - measurements.lastCounts[1]) / seconds,
                (counts[2] - measurements.lastCounts[2]) / seconds,
                (counts[3] - measurements.lastCounts[3]) / seconds,
                measurements.regionsRead.get(),
                measurements.bytesRead.get() / 1048576.0,
                measurements.readNanos.get() / 1e6,
                measurements.chunkDecodeNanos.get() / 1e6,
                measurements.chunksDecoded.get() == 0 ? 0
                    : measurements.chunkDecodeNanos.get() / 1e6 / measurements.chunksDecoded.get(),
                measurements.headersRead.get(),
                measurements.headerNanos.get() / 1e6,
                measurements.chunksRefreshed.get(),
                measurements.dropped.get(),
                residentCount.get(),
                residentInts.get() * 4 / 1048576.0,
                columns.bytes() / 1048576.0,
                (Runtime.getRuntime()
                    .totalMemory()
                    - Runtime.getRuntime()
                        .freeMemory())
                    >> 20,
                readyJobs,
                blockedJobs,
                inFlight.size(),
                plan.size(),
                measurements.deferred.get(),
                measurements.repeatedReads.get(),
                measurements.repeatedColumns.get(),
                cache.chunksRead,
                cache.filesRead,
                cache.readNanos / 1e6,
                cache.chunksWritten,
                cache.filesWritten,
                cache.writeNanos / 1e6,
                measurements.loaderBusy.get() / 1e6,
                measurements.lockWaitNanos.get() / 1e6));
        for (Worker w : workers) {
            long busy = w.busyNanos.get(), idle = w.idleNoWork.get(), waiting = w.idleWaiting.get();
            long all = Math.max(1, busy + idle + waiting);
            b.append(
                String.format(
                    " b%d %d%% busy (cpu %d%% of busy, idle %d%%, waiting data %d%%, %d jobs)",
                    w.number,
                    busy * 100 / all,
                    w.cpuNanos.get() * 100 / Math.max(1, busy),
                    idle * 100 / all,
                    waiting * 100 / all,
                    w.jobs.get()));
        }
        measurements.lastLine = now;
        measurements.lastCounts = counts;
        return b.toString();
    }
}
