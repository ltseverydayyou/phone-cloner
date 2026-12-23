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

public final class Wire implements Closeable {
    public static final int MAX = 262144;
    private static final int MAGIC = 0x56504331;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final byte[] sendKey, recvKey;
    // One Cipher per direction, still independently initialized with unique nonces.
    private Cipher encrypt, decrypt;
    private SecretKeySpec sendSpec, recvSpec;
    private final byte[] sendNonce = new byte[12], recvNonce = new byte[12];
    private final byte[] sendAad = new byte[12], recvAad = new byte[12];
    private byte[] framed, encrypted;
    private long sendSeq, recvSeq;

    private Wire(DataInputStream in, DataOutputStream out, byte[] a, byte[] b) throws GeneralSecurityException {
        this.in = in;
        this.out = out;
        sendKey = a;
        recvKey = b;
        encrypt = Cipher.getInstance("AES/GCM/NoPadding");
        decrypt = Cipher.getInstance("AES/GCM/NoPadding");
        sendSpec = new SecretKeySpec(a, "AES");
        recvSpec = new SecretKeySpec(b, "AES");
        ByteBuffer.wrap(sendAad).putInt(MAGIC);
        ByteBuffer.wrap(recvAad).putInt(MAGIC);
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

    public static Wire connect(InputStream input, OutputStream output, byte[] secret, boolean client) throws Exception {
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
        return new Wire(in, out, client ? ck : sk, client ? sk : ck);
    }

    private static void initRecord(Cipher cipher, int mode, SecretKeySpec key,
            long seq, byte[] nonce, byte[] aad) throws Exception {
        if (seq < 0) throw new IOException("Session limit reached");
        for (int i = 11; i >= 4; i--) {
            nonce[i] = aad[i] = (byte) seq;
            seq >>>= 8;
        }
        cipher.init(mode, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(aad);
    }

    private static int checkSize(int size) throws IOException {
        if (size < 17 || size > MAX + 16) throw new IOException("Invalid record size");
        return size;
    }
    private void writeRecord(byte[] data, int offset, int length) throws Exception {
        if (length <= 0 || length > MAX || offset < 0 || offset > data.length - length)
            throw new IOException("Record too large");
        initRecord(encrypt, Cipher.ENCRYPT_MODE, sendSpec, sendSeq++, sendNonce, sendAad);
        int size = length + 16;
        if (framed == null || framed.length < size + 4) framed = new byte[size + 4];
        int n = encrypt.doFinal(data, offset, length, framed, 4);
        if (n != size) throw new IOException("Invalid encrypted record size");
        framed[0] = (byte)(size >>> 24); framed[1] = (byte)(size >>> 16);
        framed[2] = (byte)(size >>> 8); framed[3] = (byte) size;
        // Write header and payload together, avoiding tiny header writes on RFCOMM/TCP.
        out.write(framed, 0, size + 4);
    }
    public void write(byte[] data) throws Exception { writeRecord(data, 0, data.length); out.flush(); }
    void writeBuffered(byte[] data, int offset, int length) throws Exception { writeRecord(data, offset, length); }
    void flush() throws IOException { out.flush(); }

    private int beginRead() throws Exception {
        int size = checkSize(in.readInt());
        if (encrypted == null || encrypted.length < size) encrypted = new byte[size];
        in.readFully(encrypted, 0, size);
        initRecord(decrypt, Cipher.DECRYPT_MODE, recvSpec, recvSeq++, recvNonce, recvAad);
        return size;
    }
    public byte[] read() throws Exception {
        int size = beginRead();
        return decrypt.doFinal(encrypted, 0, size);
    }
    // Only return a count after GCM authentication succeeds; caller must never use
    // the destination buffer on exceptions. Oversized records cannot reach disk.
    int readInto(byte[] destination) throws Exception {
        int size = beginRead();
        if (destination.length < size - 16) throw new IOException("Receive buffer too small");
        return decrypt.doFinal(encrypted, 0, size, destination, 0);
    }
    void textBuffered(String value) throws Exception {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeBuffered(bytes, 0, bytes.length);
    }
    public void text(String value) throws Exception { write(value.getBytes(StandardCharsets.UTF_8)); }
    public String text() throws Exception { return new String(read(), StandardCharsets.UTF_8); }

    @Override public void close() throws IOException {
        Arrays.fill(sendKey, (byte)0);
        Arrays.fill(recvKey, (byte)0);
        if (framed != null) Arrays.fill(framed, (byte)0);
        if (encrypted != null) Arrays.fill(encrypted, (byte)0);
        encrypt = decrypt = null; sendSpec = recvSpec = null;
        try { in.close(); } finally { out.close(); }
    }
}
