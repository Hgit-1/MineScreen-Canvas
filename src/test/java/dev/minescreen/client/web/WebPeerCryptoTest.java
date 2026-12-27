package dev.minescreen.client.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.GeneralSecurityException;
import java.util.UUID;

import org.junit.jupiter.api.Test;

final class WebPeerCryptoTest {
    @Test
    void authenticatesHandshakeAndEncryptsBothDirections() throws Exception {
        UUID token = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        UUID client = UUID.randomUUID();
        UUID server = UUID.randomUUID();
        byte[] clientNonce = WebPeerCrypto.randomNonce();
        byte[] serverNonce = WebPeerCrypto.randomNonce();

        byte[] clientProof = WebPeerCrypto.clientProof(token, group, client, clientNonce);
        assertTrue(WebPeerCrypto.matches(clientProof,
                WebPeerCrypto.clientProof(token, group, client, clientNonce)));
        assertFalse(WebPeerCrypto.matches(clientProof,
                WebPeerCrypto.clientProof(UUID.randomUUID(), group, client, clientNonce)));

        byte[] serverProof = WebPeerCrypto.serverProof(token, group, client, server,
                clientNonce, serverNonce);
        assertTrue(WebPeerCrypto.matches(serverProof,
                WebPeerCrypto.serverProof(token, group, client, server,
                        clientNonce, serverNonce)));

        WebPeerCrypto.Keys keys = WebPeerCrypto.keys(token, group, client, server,
                clientNonce, serverNonce);
        byte[] frame = "frame-data".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] encrypted = WebPeerCrypto.encrypt(keys.serverToClient(), 1L, frame);
        assertArrayEquals(frame, WebPeerCrypto.decrypt(keys.serverToClient(), 1L, encrypted));
        byte[] tampered = encrypted.clone();
        tampered[tampered.length - 1] ^= 1;
        assertThrows(GeneralSecurityException.class,
                () -> WebPeerCrypto.decrypt(keys.serverToClient(), 1L, tampered));
        assertThrows(GeneralSecurityException.class,
                () -> WebPeerCrypto.decrypt(keys.clientToServer(), 1L, encrypted));
        assertThrows(GeneralSecurityException.class,
                () -> WebPeerCrypto.decrypt(keys.serverToClient(), 2L, encrypted));
    }
}
