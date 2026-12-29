package ledger;

import static ledger.Verdict.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class LedgerTest extends LedgerFixture {
    @Test void teleportRejected() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(List.of(OK, IMPOSSIBLE_MOVE), run(a, block("a", 1000, 500_000, 0, a)));
    }
    @Test void collisionFlagged() throws IOException {
        assertEquals(List.of(OK, COLLISION), run(block("a", 0, 0, 0, null), block("b", 0, 200, 0, null)));
    }
    @Test void crossingBetweenSamplesDetected() throws IOException {
        var a = block("a", 0, -10_000, 0, null);
        var b = block("b", 0, 10_000, 0, null);
        var result = run(a, b, block("a", 1000, 10_000, 0, a), block("b", 1000, -10_000, 0, b));
        assertEquals(COLLISION, result.get(3));
    }
    @Test void verticalSeparationAccepted() throws IOException {
        assertEquals(List.of(OK, OK), run(block("a", 0, 0, 0, null), block("b", 0, 0, 5_000, null)));
    }
    @Test void jitterAccepted() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(List.of(OK, OK), run(a, block("a", 1, 150, 0, a)));
    }
    @Test void outOfOrderAccepted() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(List.of(OK, OK), run(block("a", 100, 1_000, 0, a), a));
    }
    @Test void forgeryRejected() {
        var a = block("a", 0, 0, 0, null);
        var forged = new SpatialBlock("a", 0, 0, new SpatialCoordinate(9, 9, 9), 100, "{}",
            a.prevHash(), a.signature());
        assertEquals(SparseLedgerEngine.Intake.BAD_SIGNATURE, engine.submit(forged, 1000));
    }
    @Test void historyTamperDetected() throws IOException {
        run(block("a", 0, 0, 0, null));
        var file = dir.resolve("log");
        assertTrue(SparseLedgerEngine.verify(file, engine.head()));
        var bytes = Files.readAllBytes(file);
        bytes[20] ^= 1;
        Files.write(file, bytes);
        assertFalse(SparseLedgerEngine.verify(file, engine.head()));
    }

    @Test void restartRecoversStateAndDropsTornTail() throws IOException {
        var a = block("a", 0, 0, 0, null);
        run(a);
        var head = engine.head();
        engine.close();
        Files.write(dir.resolve("log"), new byte[] {0, 0, 1}, StandardOpenOption.APPEND);
        engine = new SparseLedgerEngine(dir.resolve("log"), 500);
        engine.register("a", keys.getPublic(), 500);
        assertEquals(1, engine.recover());
        assertArrayEquals(head, engine.head());
        assertEquals(SparseLedgerEngine.Intake.TOO_LATE, engine.submit(a, 1000));
        var next = block("a", 20_000, 100, 0, a);
        engine.submit(next, 20_000);
        assertEquals(OK, engine.advance(30_000).get(0).verdict());
        assertTrue(SparseLedgerEngine.verify(dir.resolve("log"), engine.head()));
    }
}
