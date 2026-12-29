package ledger;

import java.io.*;
import java.nio.file.*;
import java.security.PublicKey;
import java.util.*;

/** History goes straight to an append-only file; RAM holds only the active window. */
public final class SparseLedgerEngine implements AutoCloseable {
    public enum Intake { BUFFERED, UNKNOWN_AGENT, BAD_SIGNATURE, TOO_LATE, FUTURE, BAD_ERROR, BAD_POSITION, FULL }
    public record Entry(SpatialBlock block, Verdict verdict) {}
    private record Agent(PublicKey key, int radiusMm) {}

    private final Map<String, Agent> agents = new java.util.concurrent.ConcurrentHashMap<>();
    private final WatermarkBuffer buffer = new WatermarkBuffer(100_000);
    private final LedgerValidator validator = new LedgerValidator(30);
    private final Path file;
    private final FileOutputStream raw;
    private final DataOutputStream log;
    private boolean ready;
    private final long latenessMs;
    private byte[] head = new byte[32];

    public SparseLedgerEngine(Path file, long latenessMs) throws IOException {
        this.latenessMs = latenessMs;
        this.file = file;
        ready = !Files.exists(file) || Files.size(file) == 0;
        raw = new FileOutputStream(file.toFile(), true);
        log = new DataOutputStream(new BufferedOutputStream(raw));
    }

    /** Call after register() and before use. Replays the log and drops a half-written last record. */
    public synchronized int recover() throws IOException {
        if (ready) return 0;
        long good = 0;
        int count = 0;
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            while (true) {
                byte[] body, stored;
                try {
                    int n = in.readInt();
                    if (n < 65 || n > 200_000) throw new IOException("corrupt length");
                    body = in.readNBytes(n);
                    stored = in.readNBytes(32);
                    if (body.length < n || stored.length < 32) break;
                } catch (EOFException e) { break; }
                byte[] next = SpatialBlock.sha256(head, body);
                if (!Arrays.equals(next, stored)) throw new IOException("log altered at record " + count);
                var b = decode(body);
                        var agent = agents.get(b.agentId());
                if (agent == null || !b.verify(agent.key())) throw new IOException("bad agent or signature");
                if (validator.validate(b, agent.radiusMm()).ordinal() != body[0])
                    throw new IOException("verdict mismatch at record " + count);
                buffer.drain(b.timeMs());
                head = next;
                good += 4 + body.length + 32;
                count++;
            }
        }
        raw.getChannel().truncate(good);
        ready = true;
        return count;
    }

    private static SpatialBlock decode(byte[] body) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(body, 1, body.length - 1));
        String id = in.readUTF();
        long seq = in.readLong(), t = in.readLong();
        var pos = new SpatialCoordinate(in.readLong(), in.readLong(), in.readLong());
        int err = in.readInt();
        String payload = in.readUTF(), prev = in.readUTF();
        return new SpatialBlock(id, seq, t, pos, err, payload, prev, in.readNBytes(64));
    }

    public synchronized void register(String id, PublicKey key, int radiusMm) {
        if (radiusMm <= 0 || radiusMm > LedgerValidator.MAX_RADIUS_MM) throw new IllegalArgumentException("radius");
        if (agents.putIfAbsent(id, new Agent(key, radiusMm)) != null) throw new IllegalStateException("registered");
    }

    /** nowMs comes from the ledger's trusted clock, never from the agent. */
    public Intake submit(SpatialBlock b, long nowMs) {
        if (!ready) throw new IllegalStateException("call recover() first");
        var agent = agents.get(b.agentId());
        if (agent == null) return Intake.UNKNOWN_AGENT;
        if (!b.verify(agent.key())) return Intake.BAD_SIGNATURE;
        return enqueue(b, nowMs);
    }

    /** Signature checks above run in parallel; only this part takes the lock. */
    private synchronized Intake enqueue(SpatialBlock b, long nowMs) {
        if (b.errorMm() < 0 || b.errorMm() > LedgerValidator.MAX_ERROR_MM) return Intake.BAD_ERROR;
        var p = b.pos();
        if (outside(p.x()) || outside(p.y()) || outside(p.z())) return Intake.BAD_POSITION;
        if (b.timeMs() > nowMs + 100) return Intake.FUTURE;
        if (buffer.isLate(b.timeMs())) return Intake.TOO_LATE;
        return buffer.offer(b) ? Intake.BUFFERED : Intake.FULL;
    }

    /** 10,000 km each way; also keeps distance arithmetic from overflowing. */
    private static boolean outside(long mm) { return mm < -10_000_000_000L || mm > 10_000_000_000L; }

    public synchronized List<Entry> advance(long nowMs) throws IOException {
        if (!ready) throw new IllegalStateException("call recover() first");
        var out = new ArrayList<Entry>();
        for (var b : buffer.drain(nowMs - latenessMs)) {
            var verdict = validator.validate(b, agents.get(b.agentId()).radiusMm());
            var body = new ByteArrayOutputStream();
            body.write(verdict.ordinal());
            body.write(b.content());
            body.write(b.signature());
            head = SpatialBlock.sha256(head, body.toByteArray());
            log.writeInt(body.size());
            body.writeTo(log);
            log.write(head);
            out.add(new Entry(b, verdict));
        }
        log.flush();
        if (!out.isEmpty()) raw.getChannel().force(false);
        return out;
    }

    /** Publish this somewhere the ledger operator cannot edit. */
    public synchronized byte[] head() { return head.clone(); }

    public static boolean verify(Path file, byte[] anchoredHead) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            byte[] h = new byte[32];
            while (in.available() > 0) {
                int n = in.readInt();
                if (n < 0 || n > 200_000) return false;
                h = SpatialBlock.sha256(h, in.readNBytes(n));
                if (!Arrays.equals(h, in.readNBytes(32))) return false;
            }
            return Arrays.equals(h, anchoredHead);
        } catch (EOFException e) { return false; }
    }

    @Override public synchronized void close() throws IOException { log.close(); }
}
