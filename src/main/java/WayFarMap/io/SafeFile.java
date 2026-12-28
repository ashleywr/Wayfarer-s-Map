package WayFarMap.io;

import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipException;

/** File operations shared by client and server. Only a proven format error permits quarantine. */
public final class SafeFile {

    public enum State {
        MISSING,
        OK,
        DAMAGED,
        NEWER,
        UNAVAILABLE
    }

    public interface Reader<T> {

        T read(InputStream input) throws IOException;
    }

    public interface Writer {

        void write(OutputStream output) throws IOException;
    }

    public static final class Damaged extends IOException {

        public Damaged(String reason) {
            super(reason);
        }

        public Damaged(Throwable cause) {
            super(cause);
        }
    }

    public static final class Newer extends IOException {

        public Newer(int version) {
            super("Made by a newer version of the mod (" + version + "), left alone");
        }
    }

    public static final class Loaded<T> {

        public final State state;
        public final T value;

        public Loaded(State state, T value) {
            this.state = state;
            this.value = value;
        }

        public boolean writable() {
            return state != State.NEWER && state != State.UNAVAILABLE;
        }
    }

    private static final Logger LOG = Logger.getLogger(SafeFile.class.getName());
    private static final Set<String> WARNED = new HashSet<>();
    private static final ConcurrentLinkedQueue<Notice> NOTICES = new ConcurrentLinkedQueue<>();

    private SafeFile() {}

    public static final class Notice {

        public final State state;
        public final String name;

        private Notice(State state, String name) {
            this.state = state;
            this.name = name;
        }
    }

    public static Notice pollNotice() {
        return NOTICES.poll();
    }

    public static synchronized void endSession() {
        WARNED.clear();
        NOTICES.clear();
    }

    private static synchronized void warn(File file, State state, Throwable cause) {
        if (WARNED.add(state + ":" + file.getAbsolutePath())) {
            LOG.log(Level.WARNING, state + " file " + file, cause);
            NOTICES.add(new Notice(state, file.getName()));
        }
    }

    /** Other files of a damaged group are moved first. The primary file is the last to disappear. */
    public static <T> Loaded<T> load(File file, Reader<T> reader, File... companions) {
        return read(file, reader, true, companions);
    }

    /** Inspect a source owned by another store without quarantining it. */
    public static <T> Loaded<T> inspect(File file, Reader<T> reader) {
        return read(file, reader, false, new File[0]);
    }

    private static <T> Loaded<T> read(File file, Reader<T> reader, boolean recover, File[] companions) {
        try {
            InputStream raw;
            try {
                if (!Files
                    .readAttributes(
                        file.toPath(),
                        java.nio.file.attribute.BasicFileAttributes.class,
                        java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    .isRegularFile()) {
                    throw new IOException("Not a regular save file: " + file);
                }
                raw = Files.newInputStream(file.toPath());
            } catch (NoSuchFileException missing) {
                if (Files.notExists(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    return new Loaded<>(State.MISSING, null);
                }
                throw missing;
            }
            try (InputStream input = raw) {
                return new Loaded<>(State.OK, reader.read(input));
            } catch (Newer newer) {
                warn(file, State.NEWER, newer);
                return new Loaded<>(State.NEWER, null);
            } catch (Damaged | EOFException | ZipException bad) {
                if (recover) quarantine(file, companions);
                warn(file, State.DAMAGED, bad);
                return new Loaded<>(State.DAMAGED, null);
            }
        } catch (IOException | RuntimeException | OutOfMemoryError failure) {
            warn(file, State.UNAVAILABLE, failure);
            return new Loaded<>(State.UNAVAILABLE, null);
        }
    }

    private static void quarantine(File primary, File[] companions) throws IOException {
        String suffix = ".bad-" + System.currentTimeMillis();
        List<Path> moved = new ArrayList<>();
        try {
            for (File file : companions) {
                Path path = file.toPath();
                if (Files.notExists(path)) continue;
                if (!Files.isRegularFile(path)) throw new IOException("Cannot move " + path);
                Files.move(path, path.resolveSibling(path.getFileName() + suffix));
                moved.add(path);
            }
            Files.move(primary.toPath(), new File(primary + suffix).toPath());
        } catch (IOException | SecurityException failure) {
            for (Path path : moved) {
                try {
                    Files.move(path.resolveSibling(path.getFileName() + suffix), path);
                } catch (IOException rollback) {
                    failure.addSuppressed(rollback);
                }
            }
            throw failure;
        }
    }

    /** The writer may close its encoder. Keep the underlying descriptor open until the data has been synced. */
    public static boolean replace(File file, Writer writer) throws IOException {
        Path target = file.toPath()
            .toAbsolutePath();
        Path dir = Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(dir, ".wayfarer-", ".tmp");
        try {
            try (FileOutputStream stream = new FileOutputStream(tmp.toFile())) {
                writer.write(new FilterOutputStream(stream) {

                    @Override
                    public void write(byte[] bytes, int off, int len) throws IOException {
                        out.write(bytes, off, len);
                    }

                    @Override
                    public void close() throws IOException {
                        flush();
                    }
                });
                stream.getFD()
                    .sync();
            }
            for (int attempt = 1;; attempt++) {
                try {
                    try {
                        Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                        return true;
                    } catch (AtomicMoveNotSupportedException e) {
                        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                        return false;
                    }
                } catch (IOException failure) {
                    if (attempt == 3) throw failure;
                    try {
                        Thread.sleep(50);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread()
                            .interrupt();
                        throw new InterruptedIOException("Interrupted replacing " + file);
                    }
                }
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
