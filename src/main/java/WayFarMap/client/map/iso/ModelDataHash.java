package WayFarMap.client.map.iso;

import java.util.Set;
import java.util.TreeSet;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** Stable model cache key. Compound order is irrelevant, list and array order matters. */
final class ModelDataHash {

    private static final long PRIME = 0x100000001B3L;

    private ModelDataHash() {}

    static long of(NBTTagCompound tag) {
        return mix(0xCBF29CE484222325L, tag);
    }

    private static long text(long h, String value) {
        h = (h ^ value.length()) * PRIME;
        for (int i = 0; i < value.length(); i++) h = (h ^ value.charAt(i)) * PRIME;
        return h;
    }

    private static long mix(long h, NBTBase tag) {
        h = (h ^ tag.getId()) * PRIME;
        if (tag instanceof NBTTagCompound) {
            NBTTagCompound compound = (NBTTagCompound) tag;
            Set<String> keys = new TreeSet<>(compound.func_150296_c());
            h = (h ^ keys.size()) * PRIME;
            for (String key : keys) h = mix(text(h, key), compound.getTag(key));
            return h;
        }
        if (tag instanceof NBTTagList) {
            // 1.7.10 has no generic indexed getter. Pop from a private copy to avoid shifting the list.
            NBTTagList list = (NBTTagList) tag.copy();
            h = (h ^ list.tagCount()) * PRIME;
            for (int i = list.tagCount() - 1; i >= 0; i--) h = mix(h, list.removeTag(i));
            return h;
        }
        if (tag.getId() == 7 || tag.getId() == 11) {
            NBTTagCompound holder = new NBTTagCompound();
            holder.setTag("", tag);
            if (tag.getId() == 7) {
                byte[] values = holder.getByteArray("");
                h = (h ^ values.length) * PRIME;
                for (byte value : values) h = (h ^ value) * PRIME;
            } else {
                int[] values = holder.getIntArray("");
                h = (h ^ values.length) * PRIME;
                for (int value : values) h = (h ^ value) * PRIME;
            }
            return h;
        }
        return text(h, tag.toString());
    }
}
