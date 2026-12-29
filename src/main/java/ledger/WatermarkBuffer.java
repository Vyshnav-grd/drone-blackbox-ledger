package ledger;

import java.util.*;

/** Holds reports until the watermark passes them, then releases them in a fixed order. */
public final class WatermarkBuffer {
    private final PriorityQueue<SpatialBlock> queue = new PriorityQueue<>(
        Comparator.comparingLong(SpatialBlock::timeMs)
            .thenComparing(SpatialBlock::agentId)
            .thenComparingLong(SpatialBlock::seq)
            .thenComparing(SpatialBlock::hash));
    private final int capacity;
    private long sealed = Long.MIN_VALUE;

    public WatermarkBuffer(int capacity) { this.capacity = capacity; }

    boolean isLate(long t) { return t <= sealed; }

    boolean offer(SpatialBlock b) {
        return queue.size() < capacity && queue.add(b);
    }

    List<SpatialBlock> drain(long watermark) {
        sealed = Math.max(sealed, watermark);
        var out = new ArrayList<SpatialBlock>();
        while (!queue.isEmpty() && queue.peek().timeMs() <= sealed) out.add(queue.poll());
        return out;
    }
}
