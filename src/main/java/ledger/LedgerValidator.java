package ledger;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Single-writer: the engine calls it in watermark order. */
public final class LedgerValidator {
    public static final int MAX_ERROR_MM = 2_000, MAX_RADIUS_MM = 5_000;
    static final long MAX_GAP_MS = 2_000, CELL_MM = 32_000;
    private final double vMaxMmPerMs; // m/s is numerically mm/ms

    private record Head(long seq, String hash, SpatialBlock good) {}
    private record Segment(SpatialBlock from, SpatialBlock to, int radius) {}

    private final Map<String, Head> heads = new HashMap<>();
    private final Map<SpatialKey, List<Segment>> cells = new ConcurrentHashMap<>();
    private long evictedAt = Long.MIN_VALUE;

    public LedgerValidator(double vMaxMetresPerSecond) { vMaxMmPerMs = vMaxMetresPerSecond; }

    Verdict validate(SpatialBlock b, int radius) {
        var head = heads.get(b.agentId());
        long expected = head == null ? 0 : head.seq() + 1;
        if (b.seq() < expected) return Verdict.REPLAY;
        String prev = head == null ? SpatialBlock.GENESIS : head.hash();
        boolean gap = b.seq() > expected;
        if (!gap && !b.prevHash().equals(prev)) return Verdict.BROKEN_LINK;

        var last = head == null ? null : head.good();
        if (last != null) {
            long dt = b.timeMs() - last.timeMs();
            double slack = last.errorMm() + b.errorMm();
            if (dt <= 0 || last.pos().distance(b.pos()) > vMaxMmPerMs * dt + slack) {
                heads.put(b.agentId(), new Head(b.seq(), b.hash(), last));
                return Verdict.IMPOSSIBLE_MOVE;
            }
        }
        heads.put(b.agentId(), new Head(b.seq(), b.hash(), b));
        evict(b.timeMs() - MAX_GAP_MS);

        // After a long silence the path is unknown, so only the new point is checked.
        var from = last == null || b.timeMs() - last.timeMs() > MAX_GAP_MS ? b : last;
        var segment = new Segment(from, b, radius);
        var verdict = gap ? Verdict.CHAIN_GAP : Verdict.OK;
        var keys = keys(segment);
        for (var key : keys) {
            for (var other : cells.getOrDefault(key, List.of())) {
                if (other.to().agentId().equals(b.agentId())) continue;
                double d = closest(segment, other);
                double body = radius + other.radius();
                double noise = b.errorMm() + other.to().errorMm();
                if (d < body - noise) verdict = Verdict.COLLISION;
                else if (d < body + noise && verdict != Verdict.COLLISION) verdict = Verdict.NEAR_MISS;
            }
        }
        for (var key : keys) cells.computeIfAbsent(key, k -> new ArrayList<>()).add(segment);
        return verdict;
    }

    private void evict(long cutoff) {
        if (cutoff < evictedAt + 500) return;
        evictedAt = cutoff;
        cells.values().forEach(l -> l.removeIf(s -> s.to().timeMs() < cutoff));
        cells.values().removeIf(List::isEmpty);
    }

    private static List<SpatialKey> keys(Segment s) {
        var a = s.from().pos();
        var b = s.to().pos();
        long m = MAX_RADIUS_MM + MAX_ERROR_MM;
        var out = new ArrayList<SpatialKey>();
        for (long x = cell(Math.min(a.x(), b.x()) - m); x <= cell(Math.max(a.x(), b.x()) + m); x++)
            for (long y = cell(Math.min(a.y(), b.y()) - m); y <= cell(Math.max(a.y(), b.y()) + m); y++)
                for (long z = cell(Math.min(a.z(), b.z()) - m); z <= cell(Math.max(a.z(), b.z()) + m); z++)
                    out.add(new SpatialKey(x, y, z));
        return out;
    }

    private static long cell(long mm) { return Math.floorDiv(mm, CELL_MM); }

    /** Minimum separation over the shared time interval, assuming straight-line motion. */
    private static double closest(Segment p, Segment q) {
        long start = Math.max(p.from().timeMs(), q.from().timeMs());
        long end = Math.min(p.to().timeMs(), q.to().timeMs());
        if (start > end) return Double.POSITIVE_INFINITY;
        double[] u = at(p, start), v = at(q, start), w = at(p, end), z = at(q, end);
        double dot = 0, len = 0;
        for (int i = 0; i < 3; i++) {
            double r = u[i] - v[i], delta = w[i] - z[i] - r;
            dot += r * delta;
            len += delta * delta;
        }
        double k = len == 0 ? 0 : Math.clamp(-dot / len, 0.0, 1.0);
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double r = u[i] - v[i], c = r + k * (w[i] - z[i] - r);
            sum += c * c;
        }
        return Math.sqrt(sum);
    }

    private static double[] at(Segment s, long t) {
        long t0 = s.from().timeMs(), t1 = s.to().timeMs();
        double f = t1 == t0 ? 1 : (double) (t - t0) / (t1 - t0);
        var a = s.from().pos();
        var b = s.to().pos();
        return new double[] {a.x() + f * (b.x() - a.x()), a.y() + f * (b.y() - a.y()), a.z() + f * (b.z() - a.z())};
    }
}
