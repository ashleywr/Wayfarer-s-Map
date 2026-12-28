package WayFarMap.client;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;

import WayFarMap.Log;

/** Profile lookups run outside rendering. SkinManager handles the texture upload on the client. */
final class TeammateSkins {

    private static final ResourceLocation DEFAULT = new ResourceLocation("textures/entity/steve.png");
    private static final Map<UUID, Entry> CACHE = new ConcurrentHashMap<>();
    private static final ExecutorService PROFILES = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "WayFarMap teammate profiles");
        thread.setDaemon(true);
        return thread;
    });

    private static final class Entry {

        final long started = System.nanoTime();
        volatile ResourceLocation skin;
    }

    private TeammateSkins() {}

    static ResourceLocation get(Minecraft mc, TeamMates.Mate mate) {
        UUID id = mate.id;
        Entry found = CACHE.get(id);
        if (found != null) {
            if (found.skin != null) return found.skin;
            if (System.nanoTime() - found.started < TimeUnit.MINUTES.toNanos(10)) return DEFAULT;
        }
        Entry entry = new Entry();
        CACHE.put(id, entry);
        String name = mate.name;
        PROFILES.execute(() -> {
            if (CACHE.get(id) != entry) return;
            try {
                GameProfile profile = mc.func_152347_ac()
                    .fillProfileProperties(new GameProfile(id, name), true);
                if (profile == null || CACHE.get(id) != entry) return;
                mc.func_152342_ad()
                    .func_152790_a(
                        profile,
                        (type, location) -> { if (type == MinecraftProfileTexture.Type.SKIN) entry.skin = location; },
                        true);
            } catch (RuntimeException | LinkageError failure) {
                Log.LOGGER.debug("Using default skin for teammate {}", id, failure);
            }
        });
        return DEFAULT;
    }

    static void clear() {
        CACHE.clear();
    }
}
