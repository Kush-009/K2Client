package dev.k2.client;

/** Low arc in blocks and ticks. The server remains authoritative for the actual landing. */
final class PearlPlan {
    static final double MIN = 10, MAX = 36;
    static final float MIN_HEALTH = 14;
    private static final double SPEED = 1.5, DRAG = .99, GRAVITY = .03;
    private PearlPlan() {}

    interface Segment {
        boolean clear(double x0, double y0, double x1, double y1);
    }
    // x is distance along a horizontal ray, y is relative to the launch position.
    static double trace(double pitch, double distance, Segment test) {
        double a = Math.toRadians(pitch);
        double vx = SPEED * Math.cos(a), vy = -SPEED * Math.sin(a);
        double x = 0, y = 0;
        for (int tick = 0; tick < 64; tick++) {
            vx *= DRAG;
            vy = (vy - GRAVITY) * DRAG;
            double next = Math.min(distance, x + vx);
            double height = y + vy * ((next - x) / vx);
            if (test != null && !test.clear(x, y, next, height)) return Double.NaN;
            if (next >= distance) return height;
            x = next;
            y = height;
        }
        return Double.NaN;
    }

    static float pitch(double distance, double rise) {
        if (!(distance >= MIN && distance <= MAX && Math.abs(rise) <= 10)) return Float.NaN;
        double up = -35, down = 50;
        if (trace(up, distance, null) < rise || trace(down, distance, null) > rise) return Float.NaN;
        for (int i = 0; i < 22; i++) {
            double mid = (up + down) / 2;
            if (trace(mid, distance, null) > rise) up = mid;
            else down = mid;
        }
        float pitch = (float)((up + down) / 2);
        // A rising shot would hit the front of the platform, not its top.
        return trace(pitch, distance - .5, null) > rise + .03 ? pitch : Float.NaN;
    }

    static boolean progress(double before, double after) {
        return before >= MIN && after <= before - 7;
    }
}
