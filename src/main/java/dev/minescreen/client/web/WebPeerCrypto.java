package dev.minescreen.client.web;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** HMAC-authenticated handshake and AES-GCM records for direct WEB frame links. */
final class WebPeerCrypto {
    static final int NONCE_BYTES = 16;
    static final int PROOF_BYTES = 32;
    static final int TAG_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private WebPeerCrypto() {
    }

    static byte[] randomNonce() {
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        return nonce;
    }

    static byte[] clientProof(UUID token, UUID groupId, UUID clientId, byte[] clientNonce) {
        return hmac(token, material("client-proof", groupId, clientId, null,
                clientNonce, null));
    }

    static byte[] serverProof(UUID token, UUID groupId, UUID clientId, UUID serverId,
            byte[] clientNonce, byte[] serverNonce) {
        return hmac(token, material("server-proof", groupId, clientId, serverId,
                clientNonce, serverNonce));
    }

    static Keys keys(UUID token, UUID groupId, UUID clientId, UUID serverId,
            byte[] clientNonce, byte[] serverNonce) {
        byte[] context = material("session", groupId, clientId, serverId,
                clientNonce, serverNonce);
        return new Keys(key(token, context, "client-to-server"),
                key(token, context, "server-to-client"));
    }

    static boolean matches(byte[] expected, byte[] supplied) {
        return expected != null && supplied != null
                && MessageDigest.isEqual(expected, supplied);
    }

    static byte[] encrypt(SecretKey key, long sequence, byte[] plaintext)
            throws GeneralSecurityException {
        if (sequence < 1L) throw new GeneralSecurityException("Invalid WEB peer sequence");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv(sequence)));
        return cipher.doFinal(plaintext);
    }

    static byte[] decrypt(SecretKey key, long sequence, byte[] ciphertext)
            throws GeneralSecurityException {
        if (sequence < 1L) throw new GeneralSecurityException("Invalid WEB peer sequence");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv(sequence)));
        return cipher.doFinal(ciphertext);
    }

    private static SecretKey key(UUID token, byte[] context, String direction) {
        byte[] label = direction.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer material = ByteBuffer.allocate(context.length + label.length + 1);
        material.put(context).put((byte) 0).put(label);
        return new SecretKeySpec(hmac(token, material.array()), "AES");
    }

    private static byte[] hmac(UUID token, byte[] message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(uuid(token), "HmacSHA256"));
            return mac.doFinal(message);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("JVM lacks WEB peer cryptography", exception);
        }
    }

    private static byte[] material(String label, UUID groupId, UUID clientId, UUID serverId,
            byte[] clientNonce, byte[] serverNonce) {
        requireNonce(clientNonce);
        if (serverNonce != null) requireNonce(serverNonce);
        byte[] labelBytes = label.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer buffer = ByteBuffer.allocate(labelBytes.length + 1 + 16 * 3
                + NONCE_BYTES * 2);
        buffer.put(labelBytes).put((byte) 0).put(uuid(groupId)).put(uuid(clientId));
        buffer.put(serverId == null ? new byte[16] : uuid(serverId));
        buffer.put(clientNonce);
        buffer.put(serverNonce == null ? new byte[NONCE_BYTES] : serverNonce);
        return buffer.array();
    }

    private static byte[] uuid(UUID value) {
        if (value == null) throw new IllegalArgumentException("Missing WEB peer identifier");
        return ByteBuffer.allocate(16).putLong(value.getMostSignificantBits())
                .putLong(value.getLeastSignificantBits()).array();
    }

    private static byte[] iv(long sequence) {
        return ByteBuffer.allocate(12).putInt(0).putLong(sequence).array();
    }

    private static void requireNonce(byte[] nonce) {
        if (nonce == null || nonce.length != NONCE_BYTES) {
            throw new IllegalArgumentException("Invalid WEB peer nonce");
        }
    }

    record Keys(SecretKey clientToServer, SecretKey serverToClient) {
    }
}
