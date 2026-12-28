package WayFarMap.client.integration;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import WayFarMap.share.ShareNetwork;

/** One layer's subscription. The server answers only positions near the player in the current dimension. */
final class MachineRequests {

    static class Site {

        final int x, y, z;
        long serverAt;

        Site(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        boolean queryServer() {
            return true;
        }

        private double distance(double px, double py, double pz) {
            double dx = x - px, dy = y - py, dz = z - pz;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private Set<Site> requested;
    private int dimension, offset;

    void clear() {
        requested = null;
        offset = 0;
    }

    /** A reply replaces just the requested page. Other pages keep their timestamps until refreshed or expired. */
    void beginReply() {
        if (requested != null) {
            for (Site site : requested) site.serverAt = 0;
        }
    }

    List<int[]> next(int current, double x, double y, double z, Collection<? extends Site> known) {
        if (dimension != current) clear();
        dimension = current;
        List<Site> nearby = new ArrayList<>();
        if (known != null) {
            for (Site site : known) {
                if (site.queryServer() && site.y >= 0
                    && site.y < 256
                    && Math.abs(site.x - x) <= 256
                    && Math.abs(site.z - z) <= 256) nearby.add(site);
            }
        }
        if (nearby.size() > ShareNetwork.MachineAsk.MAX) {
            nearby.sort(
                Comparator.comparingDouble((Site site) -> site.distance(x, y, z))
                    .thenComparingInt(site -> site.x)
                    .thenComparingInt(site -> site.z)
                    .thenComparingInt(site -> site.y));
        }
        if (offset >= nearby.size() || nearby.size() <= ShareNetwork.MachineAsk.MAX) offset = 0;
        int end = Math.min(nearby.size(), offset + ShareNetwork.MachineAsk.MAX);
        Set<Site> page = new LinkedHashSet<>(nearby.subList(offset, end));
        offset = end;
        if (page.equals(requested)) return null;
        requested = page;
        if (page.isEmpty()) return Collections.emptyList();
        List<int[]> positions = new ArrayList<>(page.size());
        for (Site site : page) positions.add(new int[] { current, site.x, site.y, site.z });
        return positions;
    }
}
