package com.vyperia.phonecloner;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

// Frozen v1 implementation for on-wire interoperability tests.
final class LegacyWire implements Closeable {
    public static final int MAX = 262144;
    private static final int MAGIC = 0x56504331;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final byte[] sendKey, recvKey;
    private long sendSeq, recvSeq;

    private LegacyWire(DataInputStream in, DataOutputStream out, byte[] a, byte[] b) {
        this.in = in;
        this.out = out;
        sendKey = a;
        recvKey = b;
    }

    public static byte[] random(int size) {
        byte[] bytes = new byte[size];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static byte[] mac(byte[] key, byte[] bytes) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(bytes);
    }

    private static byte[] join(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) size += part.length;
        ByteBuffer b = ByteBuffer.allocate(size);
        for (byte[] part : parts) b.put(part);
        return b.array();
    }

    public static LegacyWire connect(InputStream input, OutputStream output, byte[] secret, boolean client) throws Exception {
        if (secret.length != 32) throw new IOException("Invalid pairing key");
        DataInputStream in = new DataInputStream(new BufferedInputStream(input, 131072));
        DataOutputStream out = new DataOutputStream(new BufferedOutputStream(output, 131072));
        byte[] c = new byte[32], s = new byte[32];
        if (client) {
            c = random(32);
            out.writeInt(MAGIC);
            out.write(c);
            out.flush();
            if (in.readInt() != MAGIC) throw new IOException("Incompatible receiver");
            in.readFully(s);
        } else {
            if (in.readInt() != MAGIC) throw new IOException("Incompatible sender");
            in.readFully(c);
            s = random(32);
            out.writeInt(MAGIC);
            out.write(s);
            out.flush();
        }
        byte[] salt = MessageDigest.getInstance("SHA-256").digest(join(c, s));
        byte[] prk = mac(salt, secret);
        byte[] ck = mac(prk, join("VPC1 sender".getBytes(StandardCharsets.UTF_8), new byte[]{1}));
        byte[] sk = mac(prk, join("VPC1 receiver".getBytes(StandardCharsets.UTF_8), new byte[]{1}));
        byte[] mine = mac(client ? ck : sk, join(c, s));
        byte[] expected = mac(client ? sk : ck, join(c, s));
        byte[] proof = new byte[32];
        if (client) {
            out.write(mine);
            out.flush();
            in.readFully(proof);
            if (!MessageDigest.isEqual(expected, proof)) throw new IOException("Pairing code does not match");
        } else {
            in.readFully(proof);
            if (!MessageDigest.isEqual(expected, proof)) throw new IOException("Pairing code does not match");
            out.write(mine);
            out.flush();
        }
        return new LegacyWire(in, out, client ? ck : sk, client ? sk : ck);
    }

    private static byte[] crypt(int mode, byte[] key, long seq, byte[] data) throws Exception {
        if (seq < 0) throw new IOException("Session limit reached");
        byte[] nonce = ByteBuffer.allocate(12).putInt(0).putLong(seq).array();
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(ByteBuffer.allocate(12).putInt(MAGIC).putLong(seq).array());
        return cipher.doFinal(data);
    }

    public void write(byte[] data) throws Exception {
        if (data.length == 0 || data.length > MAX) throw new IOException("Record too large");
        byte[] enc = crypt(Cipher.ENCRYPT_MODE, sendKey, sendSeq++, data);
        out.writeInt(enc.length);
        out.write(enc);
        out.flush();
    }

    public byte[] read() throws Exception {
        int size = in.readInt();
        if (size < 17 || size > MAX + 16) throw new IOException("Invalid record size");
        byte[] enc = new byte[size];
        in.readFully(enc);
        return crypt(Cipher.DECRYPT_MODE, recvKey, recvSeq++, enc);
    }

    public void text(String value) throws Exception { write(value.getBytes(StandardCharsets.UTF_8)); }
    public String text() throws Exception { return new String(read(), StandardCharsets.UTF_8); }

    @Override public void close() throws IOException {
        Arrays.fill(sendKey, (byte)0);
        Arrays.fill(recvKey, (byte)0);
        try { in.close(); } finally { out.close(); }
    }
}
