package dev.k2.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Empty boxes are interchangeable. A box used by the job must still contain its verified load. */
final class BoxReservations<T> {
    static final int WAIT_TICKS = 100;
    record Box<T>(int slot, T color, int count, int contents, boolean recoverable) {}
    private record Load<T>(T color, int items) {}
    record Match(int empty, int needed, int missingLoads, int source) {
        boolean complete() { return missingLoads == 0 && empty >= needed; }
        String summary() {
            return "Empty shulkers " + empty + " (need " + needed + ")"
                + (missingLoads == 0 ? "" : " / missing packed boxes " + missingLoads);
        }
    }
    enum State { READY, WAIT, PAUSE }
    private final int capacity;
    private int emptyNeeded, waitingSince = -1;
    private final Map<Load<T>,Integer> loads = new HashMap<>();

    BoxReservations(int count, int capacity) {
        this.emptyNeeded = count;
        this.capacity = capacity;
    }

    Match scan(List<Box<T>> inventory) {
        var remaining = new HashMap<>(loads);
        int empty=0, free=-1, partial=-1;
        for (var box : inventory) {
            if (box.count() <= 0 || box.contents() < 0) continue;
            if (box.contents() == 0) {
                empty += box.count();
                if (free < 0 && box.recoverable()) free=box.slot();
                continue;
            }
            var load = new Load<>(box.color(),box.contents());
            int need = remaining.getOrDefault(load,0);
            if (need == 0) continue;
            remaining.put(load,Math.max(0,need-box.count()));
            if (partial < 0 && box.contents()<capacity && box.recoverable()) partial=box.slot();
        }
        int missing=0;
        for (int need : remaining.values()) missing+=need;
        int slot=partial>=0 ? partial : emptyNeeded>0 ? free : -1;
        return new Match(empty,emptyNeeded,missing,missing==0 && empty>=emptyNeeded ? slot : -1);
    }

    // Only called after the world box was broken and a matching item was picked up.
    void recovered(T color, int before, int after) {
        if (before < 0 || after <= before || after > capacity) throw new IllegalArgumentException("Invalid box load");
        if (before == 0) {
            if (emptyNeeded <= 0) throw new IllegalStateException("No unfilled reservation");
            emptyNeeded--;
        } else {
            var prior = new Load<>(color,before);
            int n=loads.getOrDefault(prior,0);
            if (n==0) throw new IllegalStateException("Unknown prior load");
            if (n==1) loads.remove(prior); else loads.put(prior,n-1);
        }
        loads.merge(new Load<>(color,after),1,Integer::sum);
    }

    State check(Match match, int tick) {
        if (match.complete()) {
            resetWait();
            return State.READY;
        }
        if (waitingSince < 0) waitingSince = tick;
        return tick-waitingSince >= WAIT_TICKS ? State.PAUSE : State.WAIT;
    }
    void resetWait() { waitingSince=-1; }
}
