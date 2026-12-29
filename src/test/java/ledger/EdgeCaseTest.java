package ledger;

import static ledger.SparseLedgerEngine.Intake.*;
import static ledger.Verdict.*;
import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.*;
import org.junit.jupiter.api.Test;

class EdgeCaseTest extends LedgerFixture {
    SpatialBlock raw(String id, long seq, long t, long x, int err, String prev) {
        return SpatialBlock.sign(keys.getPrivate(), id, seq, t, new SpatialCoordinate(x, 0, 0), err, "{}", prev);
    }

    // Bad input that a healthy drone should never send
    @Test void unknownDrone() {
        assertEquals(UNKNOWN_AGENT, engine.submit(block("ghost", 0, 0, 0, null), 1000));
    }
    @Test void absurdSensorError() {
        assertEquals(BAD_ERROR, engine.submit(raw("a", 0, 0, 0, -1, SpatialBlock.GENESIS), 1000));
        assertEquals(BAD_ERROR, engine.submit(raw("a", 0, 0, 0, 2_001, SpatialBlock.GENESIS), 1000));
    }
    @Test void positionOutsideTheWorld() {
        for (long x : new long[] {Long.MIN_VALUE, Long.MAX_VALUE, 10_000_000_001L})
            assertEquals(BAD_POSITION, engine.submit(raw("a", 0, 0, x, 100, SpatialBlock.GENESIS), 1000));
    }
    @Test void clockInTheFuture() {
        assertEquals(BUFFERED, engine.submit(block("a", 1100, 0, 0, null), 1000));
        assertEquals(FUTURE, engine.submit(block("b", 1101, 0, 0, null), 1000));
    }
    @Test void arrivesExactlyTooLate() throws IOException {
        engine.advance(1000);
        assertEquals(TOO_LATE, engine.submit(block("a", 500, 0, 0, null), 1000));
        assertEquals(BUFFERED, engine.submit(block("a", 501, 0, 0, null), 1000));
    }
    @Test void samePacketTwice() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(java.util.List.of(OK, REPLAY), run(a, a));
    }
    @Test void historyRewrittenByTheDrone() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(java.util.List.of(OK, BROKEN_LINK), run(a, raw("a", 1, 100, 0, 100, "f".repeat(64))));
    }
    @Test void lostPacket() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(java.util.List.of(OK, CHAIN_GAP), run(a, raw("a", 2, 100, 0, 100, "f".repeat(64))));
    }
    @Test void twoPlacesAtOneInstant() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(java.util.List.of(OK, IMPOSSIBLE_MOVE), run(a, block("a", 0, 9_000, 0, a)));
    }
    @Test void exactlyAtTopSpeed() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(java.util.List.of(OK, OK), run(a, block("a", 1000, 30_200, 0, a)));
    }
    @Test void oneMillimetreOverTopSpeed() throws IOException {
        var a = block("a", 0, 0, 0, null);
        assertEquals(java.util.List.of(OK, IMPOSSIBLE_MOVE), run(a, block("a", 1000, 30_201, 0, a)));
    }
    @Test void almostTouching() throws IOException {
        assertEquals(java.util.List.of(OK, NEAR_MISS), run(block("a", 0, 0, 0, null), block("b", 0, 1_000, 0, null)));
    }
    @Test void bufferFull() {
        var buffer = new WatermarkBuffer(1);
        assertTrue(buffer.offer(block("a", 0, 0, 0, null)));
        assertFalse(buffer.offer(block("b", 0, 0, 0, null)));
    }

    // Damage to the log itself
    @Test void wholeRecordCutOff() throws IOException {
        run(block("a", 0, 0, 0, null));
        Files.write(dir.resolve("log"), new byte[0]);
        assertFalse(SparseLedgerEngine.verify(dir.resolve("log"), engine.head()));
    }
    @Test void restartRefusesAlteredLog() throws IOException {
        run(block("a", 0, 0, 0, null));
        engine.close();
        var bytes = Files.readAllBytes(dir.resolve("log"));
        bytes[20] ^= 1;
        Files.write(dir.resolve("log"), bytes);
        engine = new SparseLedgerEngine(dir.resolve("log"), 500);
        engine.register("a", keys.getPublic(), 500);
        assertThrows(IOException.class, engine::recover);
    }
}
