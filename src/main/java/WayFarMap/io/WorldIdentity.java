package WayFarMap.io;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import WayFarMap.Log;

/** The server's world and each client's local copy have independent persistent identities. */
public final class WorldIdentity {

    private static final Gson JSON = new Gson();

    private WorldIdentity() {}

    private static SafeFile.Loaded<UUID> readId(File file) {
        return SafeFile.load(file, in -> {
            byte[] data = new byte[40];
            int length = 0;
            while (length < data.length) {
                int n = in.read(data, length, data.length - length);
                if (n < 0) break;
                length += n;
            }
            String text = new String(data, 0, length, StandardCharsets.US_ASCII).trim();
            try {
                if (text.length() != 36 || length == data.length) throw new IllegalArgumentException();
                return UUID.fromString(text);
            } catch (IllegalArgumentException invalid) {
                throw new SafeFile.Damaged("Invalid map identity");
            }
        });
    }

    public static UUID readOrCreate(File file) {
        SafeFile.Loaded<UUID> read = readId(file);
        if (read.value != null || !read.writable()) return read.value;
        return create(file);
    }

    /** The next connection must catch up from scratch after a whole flat map was cleared. */
    public static boolean resetLocalMap(File directory) {
        File file = new File(directory, "map-id.txt");
        SafeFile.Loaded<UUID> old = readId(file);
        return old.writable() && (old.value == null || create(file) != null);
    }

    private static UUID create(File file) {
        UUID id = UUID.randomUUID();
        try {
            SafeFile.replace(
                file,
                out -> out.write(
                    id.toString()
                        .getBytes(StandardCharsets.US_ASCII)));
            return id;
        } catch (IOException failure) {
            Log.LOGGER.warn("Could not save map identity " + file, failure);
            return null;
        }
    }

    /** The name is a local sanitized server address. The only value accepted from the network is a UUID. */
    public static synchronized File resolve(File address, UUID id) {
        File root = address.getParentFile();
        String name = safe(address.getName()) ? address.getName() : "unknown";
        if (id == null) return new File(root, name);
        File index = new File(root, "worlds.json");
        SafeFile.Loaded<Map<String, String>> read = JsonFile
            .load(index, JSON, new TypeToken<Map<String, String>>() {}.getType());
        Map<String, String> folders = read.value == null ? new HashMap<>() : read.value;
        String key = id.toString();
        String known = folders.get(key);
        if (safe(known) && !Files.isSymbolicLink(new File(root, known).toPath())) return new File(root, known);
        File fallback = new File(root, "world-" + key);
        if (!read.writable() || read.state == SafeFile.State.DAMAGED) return fallback;
        if (used(folders, root, name)) {
            String prefix = name + "-" + key.substring(0, 8);
            name = prefix;
            int next = 1;
            while (used(folders, root, name) || new File(root, name).exists()) name = prefix + "-" + next++;
        }
        if (fallback.isDirectory()) name = fallback.getName();
        folders.put(key, name);
        try {
            JsonFile.write(index, JSON.toJson(folders));
            return new File(root, name);
        } catch (IOException failure) {
            Log.LOGGER.warn("Unable to record world folder " + name, failure);
            return fallback;
        }
    }

    private static boolean used(Map<String, String> folders, File root, String name) {
        if (Files.isSymbolicLink(new File(root, name).toPath())) return true;
        for (String folder : folders.values()) if (name.equalsIgnoreCase(folder)) return true;
        return false;
    }

    private static boolean safe(String name) {
        return name != null && !name.isEmpty()
            && !name.equals(".")
            && !name.equals("..")
            && name.matches("[a-zA-Z0-9._-]+")
            && !name.equalsIgnoreCase("worlds.json");
    }
}
