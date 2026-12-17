package dev.k2.client;

import java.util.HashSet;
import java.util.Set;

/** Bounded consecutive restoration recovery, independent of Minecraft input and networking. */
final class RestorationRecovery {
    static final int LIMIT = 4;
    private static final int TILE = 8;
    private final Set<Long> excluded = new HashSet<>();
    private int streak,total;
    private boolean rejoinUsed;
    private static long key(int x, int z) { return ((long)x << 32) | (z & 0xffffffffL); }
    int restored(int x, int z) {
        int tx = Math.floorDiv(x, TILE), tz = Math.floorDiv(z, TILE);
        for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) excluded.add(key(tx+dx,tz+dz));
        total++;
        return ++streak;
    }
    boolean excludes(int x, int z) { return excluded.contains(key(Math.floorDiv(x,TILE),Math.floorDiv(z,TILE))); }
    int streak() { return streak; }
    int total() { return total; }
    boolean beginRejoin() {
        if(rejoinUsed||total<LIMIT)return false;
        rejoinUsed=true;reviewed();return true;
    }
    void reviewed() { streak=0;total=0; }
    void confirmed() { streak=0; }
    void clearAreas() { excluded.clear(); }
    void clear() { clearAreas(); reviewed(); rejoinUsed=false; }
}
