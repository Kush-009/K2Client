package dev.k2.client;

/** Mining counters and storage decisions, independent of menu and world timing. */
final class StoragePlan {
    static final int OFFHAND=36;
    private StoragePlan() {}

    // Repacking existing items frees slots, but cannot satisfy a new mining order.
    static int progress(boolean boxesRequired, int baseline, int loose, int stored) {
        int fresh = Math.max(0, loose + stored - baseline);
        return boxesRequired ? Math.min(stored, fresh) : fresh;
    }

    static boolean shouldPack(boolean boxesRequired, int baseline, int loose, int stored,
                              int limit, int emptySlots, boolean partialStack, int stackSize) {
        if (loose == 0 || (limit > 0 && progress(boxesRequired,baseline,loose,stored) >= limit)) return false;
        if (boxesRequired && stored >= limit) return false;
        // Always relieve a full inventory, even if the job began with all its slots occupied.
        if (emptySlots == 0 && !partialStack) return true;
        if (boxesRequired) {
            int freshLoose = Math.max(0,loose - baseline);
            if (freshLoose > 0 && (freshLoose >= 8 * stackSize || freshLoose + stored >= limit)) return true;
        }
        return emptySlots <= 1 && loose >= stackSize && (!partialStack || loose >= 8 * stackSize);
    }

    static int hotbar(int source, int selected, int emptyHotbar) {
        if (source < 0 || source > OFFHAND) throw new IllegalArgumentException("Invalid storage slot");
        if (source < 9) return source;
        return emptyHotbar >= 0 ? emptyHotbar : selected;
    }

    static int transfer(int stack, int room) {
        return Math.min(stack,Math.max(0,room));
    }

    // A singleton box frees its own slot. A stacked box needs a spare slot or
    // enough space inside to transfer at least one complete inventory stack.
    static boolean recoverable(int boxes, int emptySlots, int smallest, int space) {
        return boxes == 1 || emptySlots > 0 || (smallest > 0 && smallest <= space);
    }

    static boolean placed(boolean hasSequence, boolean acknowledged, boolean boxVisible, boolean slotUpdated) {
        return (!hasSequence || acknowledged) && boxVisible && slotUpdated;
    }
}
