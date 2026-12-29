package ledger;

import java.nio.file.*;
import java.security.KeyPairGenerator;

public class LoadTest {
    public static void main(String[] args) throws Exception {
        int drones = 200, steps = 500;
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var file = Files.createTempFile("load", ".log");
        var prev = new String[drones];
        java.util.Arrays.fill(prev, SpatialBlock.GENESIS);
        var verdicts = new java.util.EnumMap<Verdict, Integer>(Verdict.class);
        long ingestNanos = 0;
        try (var engine = new SparseLedgerEngine(file, 500)) {
            for (int d = 0; d < drones; d++) engine.register("d" + d, keys.getPublic(), 500);
            for (int s = 0; s < steps; s++) {
                long t = s * 100L;
                var batch = new SpatialBlock[drones];
                for (int d = 0; d < drones; d++) {
                    batch[d] = SpatialBlock.sign(keys.getPrivate(), "d" + d, s, t,
                        new SpatialCoordinate((d % 20) * 50_000L + s * 1_000L, (d / 20) * 50_000L, 30_000), 100, "{}", prev[d]);
                    prev[d] = batch[d].hash();
                }
                long start = System.nanoTime();
                long now = t;
                java.util.Arrays.stream(batch).parallel().forEach(b -> engine.submit(b, now));
                for (var e : engine.advance(t)) verdicts.merge(e.verdict(), 1, Integer::sum);
                ingestNanos += System.nanoTime() - start;
            }
            for (var e : engine.advance(steps * 100L + 1000)) verdicts.merge(e.verdict(), 1, Integer::sum);
            System.gc();
            var rt = Runtime.getRuntime();
            System.out.printf("verdicts=%s%nthroughput=%.0f events/s (signing excluded)%nheap after GC=%d MB%nlog=%d MB%nintact=%b%n",
                verdicts, drones * steps / (ingestNanos / 1e9), (rt.totalMemory() - rt.freeMemory()) >> 20,
                Files.size(file) >> 20, SparseLedgerEngine.verify(file, engine.head()));
        }
        Files.delete(file);
    }
}
