package ledger;

/** Millimetres as integers, so stored and hashed values are identical on every node. */
public record SpatialCoordinate(long x, long y, long z) {
    double distance(SpatialCoordinate o) {
        return Math.sqrt(sq(x - o.x) + sq(y - o.y) + sq(z - o.z));
    }
    private static double sq(double v) { return v * v; }
}
