package WayFarMap.client.integration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MachineRequestChecks {

    private MachineRequestChecks() {}

    public static void run() {
        List<MachineRequests.Site> known = new ArrayList<>();
        for (int x = -150; x <= 150; x++) known.add(new MachineRequests.Site(x, 65, 0));
        known.add(new MachineRequests.Site(257, 65, 0));
        MachineRequests requests = new MachineRequests();
        List<int[]> near = requests.next(-1, 0, 65, 0, known);
        if (near.size() != 256 || near.get(0)[1] != 0) throw new AssertionError();
        known.get(150).serverAt = 42;
        known.get(0).serverAt = 42;
        requests.beginReply();
        if (known.get(150).serverAt != 0 || known.get(0).serverAt != 42) throw new AssertionError();
        Collections.reverse(known);
        List<int[]> far = requests.next(-1, 0, 65, 0, known);
        if (far.size() != 45 || far.get(44)[1] != 150) throw new AssertionError();
        if (requests.next(-1, 0, 65, 0, known)
            .size() != 256) throw new AssertionError();
        if (!requests.next(1, 0, 65, 0, null)
            .isEmpty()) throw new AssertionError();
        if (requests.next(1, 0, 65, 0, null) != null) throw new AssertionError();
    }
}
