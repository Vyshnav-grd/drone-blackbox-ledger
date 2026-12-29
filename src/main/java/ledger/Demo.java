package ledger;

import java.nio.file.*;
import java.security.KeyPairGenerator;

public class Demo {
    public static void main(String[] args) throws Exception {
        var keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var file = Files.createTempDirectory("demo").resolve("flight.log");
        try (var engine = new SparseLedgerEngine(file, 500)) {
            for (var id : new String[] {"drone-A", "drone-B", "drone-C"}) engine.register(id, keys.getPublic(), 500);
            var a = SpatialBlock.sign(keys.getPrivate(), "drone-A", 0, 0, new SpatialCoordinate(0, 0, 10_000), 100, "{}", SpatialBlock.GENESIS);
            var b = SpatialBlock.sign(keys.getPrivate(), "drone-B", 0, 0, new SpatialCoordinate(200, 0, 10_000), 100, "{}", SpatialBlock.GENESIS);
            var c = SpatialBlock.sign(keys.getPrivate(), "drone-C", 0, 0, new SpatialCoordinate(0, 0, 20_000), 100, "{}", SpatialBlock.GENESIS);
            var jump = SpatialBlock.sign(keys.getPrivate(), "drone-C", 1, 1000, new SpatialCoordinate(500_000, 0, 20_000), 100, "{}", c.hash());
            for (var r : new SpatialBlock[] {jump, a, b, c}) engine.submit(r, 1000);
            for (var e : engine.advance(10_000))
                System.out.println("t=" + e.block().timeMs() + "ms  " + e.block().agentId() + "  " + e.verdict());
            System.out.println("Log intact: " + SparseLedgerEngine.verify(file, engine.head()));
            var bytes = Files.readAllBytes(file);
            bytes[20] ^= 1;
            Files.write(file, bytes);
            System.out.println("Log intact after editing 1 bit: " + SparseLedgerEngine.verify(file, engine.head()));
        }
    }
}
