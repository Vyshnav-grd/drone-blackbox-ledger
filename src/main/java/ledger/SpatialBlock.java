package ledger;

import java.io.*;
import java.security.*;
import java.util.HexFormat;

public record SpatialBlock(String agentId, long seq, long timeMs, SpatialCoordinate pos,
                           int errorMm, String payload, String prevHash, byte[] signature) {
    public static final String GENESIS = "0".repeat(64);

    public SpatialBlock { signature = signature.clone(); }
    @Override public byte[] signature() { return signature.clone(); }

    public static SpatialBlock sign(PrivateKey key, String agent, long seq, long t,
                                    SpatialCoordinate p, int err, String payload, String prev) {
        try {
            var s = Signature.getInstance("Ed25519");
            s.initSign(key);
            s.update(new SpatialBlock(agent, seq, t, p, err, payload, prev, new byte[0]).content());
            return new SpatialBlock(agent, seq, t, p, err, payload, prev, s.sign());
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }

    boolean verify(PublicKey key) {
        try {
            var s = Signature.getInstance("Ed25519");
            s.initVerify(key);
            s.update(content());
            return s.verify(signature);
        } catch (GeneralSecurityException e) { return false; }
    }

    /** Canonical, length-prefixed encoding. */
    byte[] content() {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeUTF(agentId); out.writeLong(seq); out.writeLong(timeMs);
            out.writeLong(pos.x()); out.writeLong(pos.y()); out.writeLong(pos.z());
            out.writeInt(errorMm); out.writeUTF(payload); out.writeUTF(prevHash);
            return bytes.toByteArray();
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public String hash() { return HexFormat.of().formatHex(sha256(content())); }

    static byte[] sha256(byte[]... parts) {
        try {
            var md = MessageDigest.getInstance("SHA-256");
            for (var p : parts) md.update(p);
            return md.digest();
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
