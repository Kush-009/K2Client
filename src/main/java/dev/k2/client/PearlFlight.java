package dev.k2.client;

/** Guard one use until a plausible teleport arrives or a bounded timeout expires. */
final class PearlFlight {
    enum Result { WAIT, LANDED, TIMEOUT, UNEXPECTED, DANGER }
    private final int start;
    private int arrived = -1, hurt = -1;
    private float loss;
    PearlFlight(int tick) { start = tick; }

    Result observe(int tick, double moved, double miss, float lost, boolean grounded) {
        if (lost > 0) {
            loss += lost;
            if (loss > 5.01f || hurt >= 0 || tick - start < 3) return Result.DANGER;
            hurt = tick;
        }
        if (moved >= 4) {
            if (miss > 4 || tick - start < 3) return Result.UNEXPECTED;
            if (arrived < 0) arrived = tick;
        }
        // Damage and position may be received in different client ticks.
        if (hurt >= 0 && arrived < 0 && tick - hurt >= 3) return Result.DANGER;
        if (arrived >= 0 && moved < 4) return Result.UNEXPECTED;
        if (arrived >= 0 && grounded && tick - arrived >= 4) return Result.LANDED;
        return tick - start >= 200 ? Result.TIMEOUT : Result.WAIT;
    }
}
