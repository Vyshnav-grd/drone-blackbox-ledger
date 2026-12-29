package ledger;

import static ledger.Verdict.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

abstract class LedgerFixture {
    @TempDir Path dir;
    SparseLedgerEngine engine;
    KeyPair keys;

    @BeforeEach void setUp() throws Exception {
        keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        engine = new SparseLedgerEngine(dir.resolve("log"), 500);
        engine.register("a", keys.getPublic(), 500);
        engine.register("b", keys.getPublic(), 500);
    }
    @AfterEach void tearDown() throws IOException { engine.close(); }

    SpatialBlock block(String id, long t, long x, long z, SpatialBlock prev) {
        return SpatialBlock.sign(keys.getPrivate(), id, prev == null ? 0 : prev.seq() + 1, t,
            new SpatialCoordinate(x, 0, z), 100, "{}", prev == null ? SpatialBlock.GENESIS : prev.hash());
    }
    List<Verdict> run(SpatialBlock... blocks) throws IOException {
        for (var b : blocks) assertEquals(SparseLedgerEngine.Intake.BUFFERED, engine.submit(b, 1000));
        return engine.advance(10_000).stream().map(SparseLedgerEngine.Entry::verdict).toList();
    }
}
