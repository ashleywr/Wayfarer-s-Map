package WayFarMap.client.integration;

import java.io.File;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import WayFarMap.client.map.MapManager;
import WayFarMap.io.FileQueue;
import WayFarMap.io.SafeFile;
import WayFarMap.share.ShareNetwork;

/** The game thread owns live machines. Only detached, layer-specific records go to the writer. */
abstract class MachineLayer<T> implements MachineScanner.Layer {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting()
        .create();
    private final String fileName;
    private final Class<T> type;
    private File file;
    private boolean readOnly, dirty;
    private long dirtySince;
    boolean inWorld, serverAnswers;
    private final MachineRequests requests = new MachineRequests();

    final void request(Minecraft mc, int layer,
        Map<Integer, ? extends Map<Long, ? extends MachineRequests.Site>> seen) {
        if (!serverAnswers || mc.theWorld == null || mc.thePlayer == null) return;
        int dimension = mc.theWorld.provider.dimensionId;
        Map<Long, ? extends MachineRequests.Site> known = seen.get(dimension);
        List<int[]> page = requests.next(
            dimension,
            mc.thePlayer.posX,
            mc.thePlayer.posY,
            mc.thePlayer.posZ,
            known == null ? null : known.values());
        if (page != null) ShareNetwork.sendToServer(new ShareNetwork.MachineAsk(layer, page));
    }

    final boolean beginReply() {
        boolean first = !serverAnswers;
        serverAnswers = true;
        requests.beginReply();
        return first;
    }

    private void reset() {
        requests.clear();
        serverAnswers = false;
        clearSession();
    }

    MachineLayer(String fileName, Class<T> type) {
        this.fileName = fileName;
        this.type = type;
    }

    /** Wait for the account folder before accepting observations. A portal keeps the same session. */
    final boolean enter(Minecraft mc) {
        if (mc.theWorld == null || mc.thePlayer == null) return false;
        File directory = MapManager.INSTANCE.getWorldDirectory();
        if (directory == null) return false;
        if (file == null || !directory.equals(file.getParentFile())) {
            saveNow();
            if (inWorld) reset();
            file = new File(directory, fileName);
            SafeFile.Loaded<T> loaded = FileQueue.LAYERS.read(file, GSON, type);
            readOnly = !loaded.writable();
            restore(loaded.value);
            dirty = false;
            inWorld = true;
        }
        return true;
    }

    public final void leave() {
        try {
            saveNow();
        } finally {
            inWorld = dirty = readOnly = false;
            file = null;
            reset();
        }
    }

    final void markDirty() {
        if (!dirty) dirtySince = System.currentTimeMillis();
        dirty = true;
    }

    final void saveIfDue() {
        if (dirty && System.currentTimeMillis() - dirtySince > 5000) saveNow();
    }

    private void saveNow() {
        if (!dirty || readOnly || file == null) return;
        FileQueue.LAYERS.write(file, GSON, snapshot());
        dirty = false;
    }

    abstract void clearSession();

    abstract void restore(T saved);

    abstract T snapshot();
}
