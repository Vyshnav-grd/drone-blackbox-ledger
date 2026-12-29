package ledger;

import com.sun.net.httpserver.*;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Local simulation: the server holds the demo drones' keys. */
public class Server {
    private static final List<String> history = new ArrayList<>();
    private static SparseLedgerEngine engine;
    private static KeyPair keys;
    private static Path file;
    private static long clock;
    private static int run;
    private static String message = "Choose a scenario.";

    public static void main(String[] args) throws Exception {
        keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        file = Files.createTempDirectory("ledger").resolve("flight.log");
        engine = new SparseLedgerEngine(file, 500);
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", 8080), 0);
        http.createContext("/", x -> reply(x, "text/html", Files.readAllBytes(Path.of("web/index.html"))));
        http.createContext("/state", x -> reply(x, "application/json", state().getBytes()));
        http.createContext("/demo", x -> {
            if (!x.getRequestMethod().equals("POST")) { x.sendResponseHeaders(405, -1); x.close(); return; }
            try { demo(x.getRequestURI().getQuery()); } catch (Exception e) { message = "Failed: " + e.getClass().getSimpleName(); }
            reply(x, "application/json", state().getBytes());
        });
        http.start();
        System.out.println("Open http://localhost:8080");
    }

    private static synchronized void demo(String s) throws Exception {
        if ("tamper".equals(s)) {
            if (history.isEmpty()) { message = "Fly a scenario first."; return; }
            var copy = Files.readAllBytes(file);
            copy[20] ^= 1;
            var altered = Files.write(file.resolveSibling("altered.log"), copy);
            message = "Original log intact: " + SparseLedgerEngine.verify(file, engine.head())
                + ". Copy with 1 bit changed intact: " + SparseLedgerEngine.verify(altered, engine.head()) + ".";
            return;
        }
        boolean crash = "collision".equals(s);
        String[] ids = {"r" + ++run + "-A", "r" + run + "-B"};
        for (var id : ids) engine.register(id, keys.getPublic(), 500);
        var prev = new String[] {SpatialBlock.GENESIS, SpatialBlock.GENESIS};
        for (int step = 0; step <= 20; step++) {
            for (int d = 0; d < 2; d++) {
                long x = (d == 0 ? -1 : 1) * (20_000 - step * 2_000L);
                long z = crash || d == 0 ? 10_000 : 16_000;
                var b = SpatialBlock.sign(keys.getPrivate(), ids[d], step, clock + step * 200L,
                    new SpatialCoordinate(x, 0, z), 100, "{}", prev[d]);
                prev[d] = b.hash();
                engine.submit(b, clock + 15_000);
            }
        }
        int flagged = 0;
        for (var e : engine.advance(clock + 15_000)) {
            var p = e.block().pos();
            if (e.verdict() != Verdict.OK) flagged++;
            history.add(String.format("{\"id\":\"%s\",\"run\":%d,\"t\":%d,\"x\":%d,\"y\":%d,\"z\":%d,\"v\":\"%s\"}",
                e.block().agentId(), run, e.block().timeMs() - clock, p.x(), p.y(), p.z(), e.verdict()));
        }
        while (history.size() > 2000) history.remove(0);
        clock += 20_000;
        message = "Run " + run + ": " + flagged + " reports flagged.";
    }

    private static synchronized String state() {
        var rt = Runtime.getRuntime();
        return "{\"run\":" + run + ",\"heapMb\":" + ((rt.totalMemory() - rt.freeMemory()) >> 20)
            + ",\"message\":\"" + message + "\",\"events\":[" + String.join(",", history) + "]}";
    }

    private static void reply(HttpExchange x, String type, byte[] body) throws IOException {
        x.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        x.sendResponseHeaders(200, body.length);
        try (var out = x.getResponseBody()) { out.write(body); }
    }
}
