package dev.minescreen.client.web;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32;

import javax.crypto.SecretKey;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.minescreen.MineScreenConfig;
import dev.minescreen.ScreenGroup;
import dev.minescreen.client.content.ScreenRenderSource;
import dev.minescreen.network.WebPeerActionPolicy;
import dev.minescreen.network.WebPeerDirectoryPayload;
import dev.minescreen.network.IpLiteral;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.system.MemoryUtil;

/**
 * One peer-distributed browser surface. A deterministic binary tree limits every source/relay to
 * two normal children; unreachable parents fall back toward the root. JPEG bytes are relayed
 * unchanged, so intermediate players neither decode/re-encode for forwarding nor reduce quality.
 */
final class WebPeerSession {
    static final int MESSAGE_FRAME = 1;
    static final int MESSAGE_STATE = 2;
    static final int MESSAGE_COMMAND = WebPeerActionPolicy.MESSAGE_COMMAND;
    static final int MESSAGE_INPUT = WebPeerActionPolicy.MESSAGE_INPUT;

    static final int COMMAND_NAVIGATE = WebPeerActionPolicy.COMMAND_NAVIGATE;
    static final int COMMAND_BACK = WebPeerActionPolicy.COMMAND_BACK;
    static final int COMMAND_FORWARD = WebPeerActionPolicy.COMMAND_FORWARD;
    static final int COMMAND_RELOAD = WebPeerActionPolicy.COMMAND_RELOAD;
    static final int COMMAND_OPEN_TAB = WebPeerActionPolicy.COMMAND_OPEN_TAB;
    static final int COMMAND_ACTIVATE_TAB = WebPeerActionPolicy.COMMAND_ACTIVATE_TAB;
    static final int COMMAND_CLOSE_TAB = WebPeerActionPolicy.COMMAND_CLOSE_TAB;
    static final int COMMAND_SET_SPLIT_LAYOUT = WebPeerActionPolicy.COMMAND_SET_SPLIT_LAYOUT;

    static final int INPUT_FOCUS = WebPeerActionPolicy.INPUT_FOCUS;
    static final int INPUT_MOUSE_MOVE = WebPeerActionPolicy.INPUT_MOUSE_MOVE;
    static final int INPUT_MOUSE_PRESS = WebPeerActionPolicy.INPUT_MOUSE_PRESS;
    static final int INPUT_MOUSE_RELEASE = WebPeerActionPolicy.INPUT_MOUSE_RELEASE;
    static final int INPUT_MOUSE_WHEEL = WebPeerActionPolicy.INPUT_MOUSE_WHEEL;
    static final int INPUT_KEY_PRESS = WebPeerActionPolicy.INPUT_KEY_PRESS;
    static final int INPUT_KEY_RELEASE = WebPeerActionPolicy.INPUT_KEY_RELEASE;
    static final int INPUT_KEY_TYPED = WebPeerActionPolicy.INPUT_KEY_TYPED;
    static final int INPUT_CANCEL_POINTER_LOCK =
            WebPeerActionPolicy.INPUT_CANCEL_POINTER_LOCK;

    private static final int MAX_MESSAGE_BYTES = 8_500_000;
    private static final int MAX_JPEG_BYTES = 8_388_608;
    private static final int MAX_STATE_BYTES = 131_072;
    private static final int MAX_DIRECT_CHILDREN = 8;
    private static final long MAX_CAPTURE_PIXELS = 16_777_216L;
    private static final long CONNECT_RETRY_NANOS = TimeUnit.SECONDS.toNanos(2L);
    private static final ExecutorService CODEC_EXECUTOR = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "minescreen-web-peer-codec");
        thread.setDaemon(true);
        return thread;
    });

    private final UUID groupId;
    private final McefBrowserSession owner;
    private final PeerFrameTexture frameTexture;
    private final ConcurrentHashMap<UUID, PeerLink> children = new ConcurrentHashMap<>();
    private final AtomicBoolean connecting = new AtomicBoolean();
    private final AtomicBoolean capturePending = new AtomicBoolean();
    private final AtomicLong sequence = new AtomicLong();
    private volatile ScreenGroup group;
    private volatile UUID token;
    private volatile List<WebPeerDirectoryPayload.Peer> peers = List.of();
    private volatile PeerLink parent;
    private volatile UUID desiredParent;
    private volatile boolean root;
    private volatile long lastAnnounceNanos;
    private volatile long lastCaptureNanos;
    private volatile long lastStateNanos;
    private volatile long nextConnectAttemptNanos;
    private volatile List<BrowserSession.TabInfo> remoteTabs = List.of();
    private volatile int remoteActiveTab = -1;
    private volatile int remoteInputWidth;
    private volatile int remoteInputHeight;
    private volatile boolean remoteFramesEnabled = true;
    private volatile boolean remotePointerLocked;
    private volatile boolean publishedFrameEnabled = true;
    private volatile boolean publishedPointerLocked;
    private volatile long lastRemoteFrameSequence;
    private volatile long lastEncodedCrc = Long.MIN_VALUE;
    private volatile byte[] latestFrameMessage;
    private volatile byte[] latestStateMessage;
    private long uploadWindowNanos;
    private long uploadWindowBytes;
    private volatile boolean closed;

    WebPeerSession(ScreenGroup group, McefBrowserSession owner) {
        this.group = group;
        this.groupId = group.groupId();
        this.owner = owner;
        this.frameTexture = new PeerFrameTexture(groupId, CODEC_EXECUTOR);
    }

    synchronized void updateDirectory(WebPeerDirectoryPayload directory) {
        if (closed || !directory.screenId().equals(groupId)) {
            return;
        }
        UUID previousToken = token;
        token = directory.token();
        if (previousToken != null && !previousToken.equals(token)) {
            nextConnectAttemptNanos = 0L;
            lastRemoteFrameSequence = 0L;
            remoteFramesEnabled = true;
            remotePointerLocked = false;
            lastEncodedCrc = Long.MIN_VALUE;
            lastStateNanos = 0L;
            latestFrameMessage = null;
            latestStateMessage = null;
            frameTexture.invalidate();
            PeerLink upstream = parent;
            parent = null;
            if (upstream != null) upstream.close();
            children.values().forEach(PeerLink::close);
            children.clear();
        }
        List<WebPeerDirectoryPayload.Peer> ordered = new ArrayList<>();
        Set<UUID> seen = new LinkedHashSet<>();
        for (WebPeerDirectoryPayload.Peer peer : directory.peers()) {
            if (seen.add(peer.playerId())) ordered.add(peer);
        }
        peers = List.copyOf(ordered);
        Minecraft minecraft = Minecraft.getInstance();
        UUID localId = minecraft.player == null ? null : minecraft.player.getUUID();
        int localIndex = -1;
        for (int index = 0; index < peers.size(); index++) {
            if (peers.get(index).playerId().equals(localId)) {
                localIndex = index;
                break;
            }
        }
        root = localIndex == 0;
        desiredParent = localIndex > 0
                ? peers.get((localIndex - 1) / 2).playerId() : null;
        PeerLink current = parent;
        if (current != null && (root || !containsPeer(current.remoteId)
                || current.remoteId.equals(localId))) {
            current.close();
            parent = null;
        }
        children.entrySet().removeIf(entry -> {
            if (containsPeer(entry.getKey())) {
                return false;
            }
            entry.getValue().close();
            return true;
        });
    }

    synchronized boolean accept(Socket socket, DataInputStream input, UUID playerId, byte[] clientNonce,
            byte[] suppliedProof) {
        UUID expected = token;
        UUID localId = localPlayerId();
        int localIndex = peerIndex(localId);
        int remoteIndex = peerIndex(playerId);
        if (closed || expected == null || localId == null || localIndex < 0
                || remoteIndex <= localIndex || !matchesPeerAddress(socket, playerId)
                || !children.containsKey(playerId) && children.size() >= MAX_DIRECT_CHILDREN
                || !WebPeerCrypto.matches(WebPeerCrypto.clientProof(expected, groupId, playerId,
                        clientNonce), suppliedProof)) {
            return false;
        }
        try {
            byte[] serverNonce = WebPeerCrypto.randomNonce();
            DataOutputStream output = new DataOutputStream(
                    new BufferedOutputStream(socket.getOutputStream()));
            output.writeByte(1);
            output.writeLong(localId.getMostSignificantBits());
            output.writeLong(localId.getLeastSignificantBits());
            output.write(serverNonce);
            output.write(WebPeerCrypto.serverProof(expected, groupId, playerId, localId,
                    clientNonce, serverNonce));
            output.flush();
            WebPeerCrypto.Keys keys = WebPeerCrypto.keys(expected, groupId, playerId, localId,
                    clientNonce, serverNonce);
            socket.setSoTimeout(0);
            PeerLink link = new PeerLink(socket, input, output, playerId,
                    keys.serverToClient(), keys.clientToServer());
            PeerLink previous = children.put(playerId, link);
            if (previous != null) {
                previous.close();
            }
            link.start(false);
            sendInitial(link);
            return true;
        } catch (IOException | RuntimeException exception) {
            return false;
        }
    }

    void tick(ScreenGroup currentGroup, int textureId, int inputWidth, int inputHeight,
            List<BrowserSession.TabInfo> tabs, boolean visible, boolean frameEnabled,
            boolean pointerLocked) {
        if (closed) {
            return;
        }
        group = currentGroup;
        long now = System.nanoTime();
        if (now - lastAnnounceNanos >= TimeUnit.SECONDS.toNanos(5L)) {
            lastAnnounceNanos = now;
            dev.minescreen.client.network.ClientNetworkState.sendWebPeerAnnouncement(
                    currentGroup, WebPeerServicePort.port(), true);
        }
        if (!root && parent == null && token != null && !peers.isEmpty()
                && now >= nextConnectAttemptNanos) {
            nextConnectAttemptNanos = now + CONNECT_RETRY_NANOS;
            connectParent();
        }
        if (!root || children.isEmpty()) {
            return;
        }
        if (publishedFrameEnabled != frameEnabled
                || publishedPointerLocked != pointerLocked) {
            publishedFrameEnabled = frameEnabled;
            publishedPointerLocked = pointerLocked;
            lastStateNanos = 0L;
            if (frameEnabled) {
                lastEncodedCrc = Long.MIN_VALUE;
            } else {
                latestFrameMessage = null;
            }
        }
        if (now - lastStateNanos >= TimeUnit.SECONDS.toNanos(1L)) {
            lastStateNanos = now;
            broadcast(encodeState(tabs, frameEnabled, pointerLocked,
                    inputWidth, inputHeight));
        }
        long interval = TimeUnit.SECONDS.toNanos(1L)
                / Math.max(1, MineScreenConfig.WEB_PEER_FPS.get());
        if (frameEnabled && visible && RenderSystem.isOnRenderThread() && textureId > 0
                && inputWidth > 0 && inputHeight > 0
                && now - lastCaptureNanos >= interval && capturePending.compareAndSet(false, true)) {
            lastCaptureNanos = now;
            capture(textureId);
        }
    }

    boolean usesRemoteFrame() {
        return !root && parent != null && remoteFramesEnabled && frameTexture.ready()
                && System.nanoTime() - frameTexture.lastDecodeNanos()
                        < TimeUnit.SECONDS.toNanos(5L);
    }

    int currentLightLevel() {
        return frameTexture.currentLightLevel();
    }

    ScreenRenderSource renderSource() {
        return usesRemoteFrame() ? frameTexture.renderSource() : null;
    }

    List<BrowserSession.TabInfo> remoteTabs() {
        return usesRemoteFrame() ? remoteTabs : List.of();
    }

    int remoteActiveTab() {
        return usesRemoteFrame() ? remoteActiveTab : -1;
    }

    int remoteInputWidth() {
        return usesRemoteFrame() ? remoteInputWidth : 0;
    }

    int remoteInputHeight() {
        return usesRemoteFrame() ? remoteInputHeight : 0;
    }

    boolean remotePointerLocked() {
        return usesRemoteFrame() && remotePointerLocked;
    }

    boolean sendCommand(MessageWriter writer) {
        return sendAuthorizedAction(WebPeerActionPolicy.MESSAGE_COMMAND, writer);
    }

    boolean sendInput(MessageWriter writer) {
        return sendAuthorizedAction(WebPeerActionPolicy.MESSAGE_INPUT, writer);
    }

    void shutdown() {
        if (closed) {
            return;
        }
        closed = true;
        PeerLink upstream = parent;
        parent = null;
        if (upstream != null) {
            upstream.close();
        }
        children.values().forEach(PeerLink::close);
        children.clear();
        latestFrameMessage = null;
        latestStateMessage = null;
        frameTexture.close();
    }

    void acceptServerAction(byte[] message) {
        if (!closed && root && WebPeerActionPolicy.valid(message,
                BrowserRequestPolicy::isAllowed)) {
            owner.applyPeerMessage(message);
        }
    }

    boolean root() {
        return root;
    }

    boolean matches(net.minecraft.resources.ResourceLocation dimension,
            net.minecraft.core.BlockPos master) {
        ScreenGroup current = group;
        return current != null && current.dimension().location().equals(dimension)
                && current.master().equals(master);
    }

    private boolean sendAuthorizedAction(int type, MessageWriter writer) {
        UUID localId = localPlayerId();
        boolean authoritativeRoot = root && token != null && localId != null
                && containsPeer(localId);
        if (!authoritativeRoot && !usesRemoteFrame()) {
            return false;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.writeByte(type);
                writer.write(output);
            }
            byte[] message = bytes.toByteArray();
            if (WebPeerActionPolicy.valid(message, BrowserRequestPolicy::isAllowed)) {
                dev.minescreen.client.network.ClientNetworkState.sendWebPeerAction(group, message);
            }
        } catch (IOException | RuntimeException exception) {
            // The action remains consumed. Falling back to the local browser while a peer frame is
            // authoritative would bypass the server ACL and make the visible page diverge.
        }
        return true;
    }

    private void connectParent() {
        if (!connecting.compareAndSet(false, true)) {
            return;
        }
        UUID localId = Minecraft.getInstance().player == null
                ? null : Minecraft.getInstance().player.getUUID();
        UUID currentToken = token;
        List<WebPeerDirectoryPayload.Peer> candidates = parentCandidates(localId);
        Thread thread = new Thread(() -> {
            try {
                for (WebPeerDirectoryPayload.Peer candidate : candidates) {
                    if (closed || parent != null || currentToken == null) {
                        return;
                    }
                    PeerLink link = connect(candidate, localId, currentToken);
                    if (link != null) {
                        synchronized (WebPeerSession.this) {
                            if (closed || !currentToken.equals(token) || parent != null) {
                                link.close();
                                return;
                            }
                            // Frame sequence ordering is scoped to one authenticated upstream link.
                            // A replacement parent legitimately replays its cached latest frame,
                            // which may have the same root sequence as the stale local texture.
                            lastRemoteFrameSequence = 0L;
                            latestFrameMessage = null;
                            frameTexture.invalidate();
                            parent = link;
                            nextConnectAttemptNanos = 0L;
                        }
                        link.start(true);
                        return;
                    }
                }
            } finally {
                connecting.set(false);
            }
        }, "minescreen-web-peer-connect");
        thread.setDaemon(true);
        thread.start();
    }

    private List<WebPeerDirectoryPayload.Peer> parentCandidates(UUID localId) {
        Set<UUID> order = new LinkedHashSet<>();
        if (desiredParent != null) {
            order.add(desiredParent);
        }
        int localIndex = -1;
        for (int index = 0; index < peers.size(); index++) {
            if (peers.get(index).playerId().equals(localId)) {
                localIndex = index;
                break;
            }
        }
        for (int index = 0; index < localIndex; index++) {
            order.add(peers.get(index).playerId());
        }
        List<WebPeerDirectoryPayload.Peer> result = new ArrayList<>();
        for (UUID id : order) {
            peers.stream().filter(peer -> peer.playerId().equals(id)).findFirst()
                    .ifPresent(result::add);
        }
        return result;
    }

    private PeerLink connect(WebPeerDirectoryPayload.Peer peer, UUID localId, UUID currentToken) {
        if (localId == null || !allowedPeerEndpoint(peer.host())) {
            return null;
        }
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(peer.host(), peer.port()), 2_500);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5_000);
            DataOutputStream output = new DataOutputStream(
                    new BufferedOutputStream(socket.getOutputStream()));
            byte[] clientNonce = WebPeerCrypto.randomNonce();
            output.writeInt(WebPeerService.MAGIC);
            output.writeByte(WebPeerService.VERSION);
            output.writeLong(groupId.getMostSignificantBits());
            output.writeLong(groupId.getLeastSignificantBits());
            output.writeLong(localId.getMostSignificantBits());
            output.writeLong(localId.getLeastSignificantBits());
            output.write(clientNonce);
            output.write(WebPeerCrypto.clientProof(currentToken, groupId, localId, clientNonce));
            output.flush();
            DataInputStream input = new DataInputStream(
                    new BufferedInputStream(socket.getInputStream()));
            if (input.readUnsignedByte() != 1) throw new IOException("WEB peer rejected handshake");
            UUID serverId = new UUID(input.readLong(), input.readLong());
            byte[] serverNonce = input.readNBytes(WebPeerCrypto.NONCE_BYTES);
            byte[] serverProof = input.readNBytes(WebPeerCrypto.PROOF_BYTES);
            if (!serverId.equals(peer.playerId())
                    || serverNonce.length != WebPeerCrypto.NONCE_BYTES
                    || serverProof.length != WebPeerCrypto.PROOF_BYTES
                    || !WebPeerCrypto.matches(WebPeerCrypto.serverProof(currentToken, groupId,
                            localId, serverId, clientNonce, serverNonce), serverProof)) {
                throw new IOException("WEB peer authentication failed");
            }
            WebPeerCrypto.Keys keys = WebPeerCrypto.keys(currentToken, groupId, localId,
                    serverId, clientNonce, serverNonce);
            socket.setSoTimeout(0);
            return new PeerLink(socket, input, output, peer.playerId(), keys.clientToServer(),
                    keys.serverToClient());
        } catch (IOException exception) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            return null;
        }
    }

    private void capture(int textureId) {
        ByteBuffer pixels = null;
        try {
            int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            int previousPackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
            int actualWidth;
            int actualHeight;
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
                actualWidth = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0,
                        GL11.GL_TEXTURE_WIDTH);
                actualHeight = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0,
                        GL11.GL_TEXTURE_HEIGHT);
                long pixelCount = (long) actualWidth * actualHeight;
                long byteCount = pixelCount * 4L;
                if (actualWidth < 1 || actualHeight < 1 || pixelCount > MAX_CAPTURE_PIXELS
                        || byteCount > Integer.MAX_VALUE) {
                    capturePending.set(false);
                    return;
                }
                // calloc is defense-in-depth for buggy drivers that return a short texture read.
                pixels = MemoryUtil.memCalloc((int) byteCount);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA,
                        GL11.GL_UNSIGNED_BYTE, pixels);
            } finally {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previous);
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, previousPackBuffer);
            }
            int byteCount = Math.multiplyExact(Math.multiplyExact(actualWidth, actualHeight), 4);
            byte[] rgba = new byte[byteCount];
            pixels.get(0, rgba);
            CODEC_EXECUTOR.execute(() -> {
                try {
                    byte[] jpeg = encodeJpeg(rgba, actualWidth, actualHeight);
                    CRC32 checksum = new CRC32();
                    checksum.update(jpeg);
                    long value = checksum.getValue();
                    if (value != lastEncodedCrc) {
                        // Keep retrying an unchanged page when the current upload window is full;
                        // otherwise one throttled static frame could be missed permanently.
                        if (broadcast(encodeFrame(jpeg))) lastEncodedCrc = value;
                    }
                } finally {
                    capturePending.set(false);
                }
            });
        } catch (RuntimeException exception) {
            capturePending.set(false);
        } finally {
            if (pixels != null) {
                MemoryUtil.memFree(pixels);
            }
        }
    }

    private static byte[] encodeJpeg(byte[] rgba, int sourceWidth, int sourceHeight) {
        double scale = Math.min(1.0D,
                MineScreenConfig.WEB_PEER_MAX_WIDTH.get() / (double) sourceWidth);
        scale = Math.min(scale, Math.sqrt(2_073_600.0D / ((double) sourceWidth * sourceHeight)));
        int width = Math.max(1, (int) Math.round(sourceWidth * scale));
        int height = Math.max(1, (int) Math.round(sourceHeight * scale));
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
        byte[] bgr = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
        int output = 0;
        for (int y = 0; y < height; y++) {
            int sourceY = Math.min(sourceHeight - 1, y * sourceHeight / height);
            for (int x = 0; x < width; x++) {
                int sourceX = Math.min(sourceWidth - 1, x * sourceWidth / width);
                int input = (sourceY * sourceWidth + sourceX) * 4;
                bgr[output++] = rgba[input + 2];
                bgr[output++] = rgba[input + 1];
                bgr[output++] = rgba[input];
            }
        }
        try {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(width * height / 4);
            try (ImageOutputStream outputStream = ImageIO.createImageOutputStream(bytes)) {
                writer.setOutput(outputStream);
                ImageWriteParam parameters = writer.getDefaultWriteParam();
                parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                parameters.setCompressionQuality(MineScreenConfig.WEB_PEER_JPEG_QUALITY.get() / 100.0F);
                writer.write(null, new IIOImage(image, null, null), parameters);
            } finally {
                writer.dispose();
            }
            byte[] jpeg = bytes.toByteArray();
            if (jpeg.length > MAX_JPEG_BYTES) {
                throw new IllegalStateException("Peer WEB JPEG exceeds frame limit");
            }
            return jpeg;
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to encode peer WEB frame", exception);
        }
    }

    private byte[] encodeFrame(byte[] jpeg) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(jpeg.length + 32);
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.writeByte(MESSAGE_FRAME);
                output.writeLong(sequence.incrementAndGet());
                output.writeInt(jpeg.length);
                output.write(jpeg);
            }
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private byte[] encodeState(List<BrowserSession.TabInfo> tabs, boolean frameEnabled,
            boolean pointerLocked, int inputWidth, int inputHeight) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(256);
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.writeByte(MESSAGE_STATE);
                output.writeBoolean(frameEnabled);
                output.writeBoolean(pointerLocked);
                output.writeInt(Math.max(1, Math.min(8_192, inputWidth)));
                output.writeInt(Math.max(1, Math.min(8_192, inputHeight)));
                output.writeByte(Math.min(16, tabs.size()));
                for (BrowserSession.TabInfo tab : tabs.stream().limit(16).toList()) {
                    output.writeInt(tab.index());
                    output.writeBoolean(tab.active());
                    output.writeUTF(limit(tab.title(), 256));
                    output.writeUTF(limit(tab.url(), 2048));
                }
            }
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private boolean broadcast(byte[] message) {
        if (message.length < 1) return false;
        int type = message[0] & 0xFF;
        if (type == MESSAGE_FRAME) latestFrameMessage = message;
        else if (type == MESSAGE_STATE) latestStateMessage = message;
        int childCount = children.size();
        if (childCount == 0) return true;
        if (type == MESSAGE_FRAME
                && !reserveUpload((long) message.length * childCount)) {
            return false;
        }
        children.values().forEach(link -> link.send(message));
        return true;
    }

    private void sendInitial(PeerLink link) {
        byte[] state = latestStateMessage;
        if (state != null) link.send(state);
        byte[] frame = latestFrameMessage;
        if (frame != null && reserveUpload(frame.length)) link.send(frame);
    }

    private synchronized boolean reserveUpload(long bytes) {
        long now = System.nanoTime();
        if (uploadWindowNanos == 0L || now - uploadWindowNanos >= TimeUnit.SECONDS.toNanos(1L)) {
            uploadWindowNanos = now;
            uploadWindowBytes = 0L;
        }
        long limit = MineScreenConfig.WEB_PEER_MAX_UPLOAD_KBPS.get() * 1024L / 8L;
        if (uploadWindowBytes + bytes > limit) {
            return false;
        }
        uploadWindowBytes += bytes;
        return true;
    }

    private void onDownstream(byte[] message) {
        if (message.length < 1) {
            return;
        }
        int type = message[0] & 0xFF;
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(message))) {
            input.readUnsignedByte();
            if (type == MESSAGE_FRAME) {
                long frameSequence = input.readLong();
                int length = input.readInt();
                if (!remoteFramesEnabled || frameSequence <= lastRemoteFrameSequence
                        || length < 1 || length > MAX_JPEG_BYTES
                        || length != input.available()) {
                    return;
                }
                byte[] jpeg = input.readNBytes(length);
                if (JpegHeaderPolicy.inspect(jpeg, 8_192, 2_073_600L) == null) return;
                lastRemoteFrameSequence = frameSequence;
                frameTexture.accept(jpeg);
                broadcast(message);
            } else if (type == MESSAGE_STATE) {
                if (message.length > MAX_STATE_BYTES) return;
                int frameFlag = input.readUnsignedByte();
                int pointerFlag = input.readUnsignedByte();
                if (frameFlag > 1 || pointerFlag > 1) return;
                int inputWidth = input.readInt();
                int inputHeight = input.readInt();
                if (inputWidth < 1 || inputWidth > 8_192
                        || inputHeight < 1 || inputHeight > 8_192) return;
                int count = input.readUnsignedByte();
                if (count > 16) {
                    return;
                }
                List<BrowserSession.TabInfo> tabs = new ArrayList<>(count);
                Set<Integer> indices = new LinkedHashSet<>();
                int active = -1;
                for (int index = 0; index < count; index++) {
                    int tabIndex = input.readInt();
                    boolean selected = input.readBoolean();
                    String title = input.readUTF();
                    String url = input.readUTF();
                    if (tabIndex < 0 || tabIndex >= 16 || !indices.add(tabIndex)
                            || title.length() > 256 || url.length() > 2_048
                            || !safeMetadataUrl(url)
                            || selected && active >= 0) {
                        return;
                    }
                    tabs.add(new BrowserSession.TabInfo(tabIndex, title, url, selected));
                    if (selected) {
                        active = tabIndex;
                    }
                }
                if (input.available() != 0) return;
                remoteTabs = List.copyOf(tabs);
                remoteActiveTab = active;
                remoteInputWidth = inputWidth;
                remoteInputHeight = inputHeight;
                remoteFramesEnabled = frameFlag == 1;
                remotePointerLocked = pointerFlag == 1;
                if (!remoteFramesEnabled) latestFrameMessage = null;
                broadcast(message);
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private boolean containsPeer(UUID playerId) {
        if (playerId == null) return false;
        return peers.stream().anyMatch(peer -> peer.playerId().equals(playerId));
    }

    private int peerIndex(UUID playerId) {
        if (playerId == null) return -1;
        for (int index = 0; index < peers.size(); index++) {
            if (peers.get(index).playerId().equals(playerId)) return index;
        }
        return -1;
    }

    private boolean matchesPeerAddress(Socket socket, UUID playerId) {
        WebPeerDirectoryPayload.Peer expected = peers.stream()
                .filter(peer -> peer.playerId().equals(playerId)).findFirst().orElse(null);
        if (expected == null || socket.getInetAddress() == null
                || !allowedPeerEndpoint(expected.host())) return false;
        InetAddress expectedAddress = IpLiteral.parse(expected.host());
        return expectedAddress != null && expectedAddress.equals(socket.getInetAddress());
    }

    /**
     * A public Minecraft server must not be able to turn opt-in peer discovery into a probe of the
     * client's loopback or private network. Private peer addresses remain available when the
     * Minecraft connection itself is private, and loopback peers only when that connection is
     * loopback.
     */
    private static boolean allowedPeerEndpoint(String host) {
        InetAddress peerAddress = IpLiteral.parse(host);
        if (peerAddress == null || peerAddress.isAnyLocalAddress()
                || peerAddress.isMulticastAddress()) return false;
        net.minecraft.client.multiplayer.ClientPacketListener listener =
                Minecraft.getInstance().getConnection();
        SocketAddress serverRemote = listener == null ? null
                : listener.getConnection().getRemoteAddress();
        if (!(serverRemote instanceof InetSocketAddress serverSocket)
                || serverSocket.getAddress() == null) return false;
        int peerScope = addressScope(peerAddress);
        int serverScope = addressScope(serverSocket.getAddress());
        return peerScope >= 0 && serverScope >= peerScope;
    }

    /** Public = 0, private/link-local = 1, loopback = 2, unusable = -1. */
    private static int addressScope(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isMulticastAddress()) return -1;
        if (address.isLoopbackAddress()) return 2;
        byte[] bytes = address.getAddress();
        boolean uniqueLocal = bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
        boolean carrierGradeNat = bytes.length == 4 && (bytes[0] & 0xFF) == 100
                && (bytes[1] & 0xC0) == 64;
        return address.isSiteLocalAddress() || address.isLinkLocalAddress()
                || uniqueLocal || carrierGradeNat ? 1 : 0;
    }

    private static String limit(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static boolean safeMetadataUrl(String value) {
        if (value == null || value.isBlank() || value.equalsIgnoreCase("about:blank")) {
            return value != null;
        }
        try {
            // Metadata is never opened here. Keep this check allocation/bounds oriented and avoid
            // letting a compromised relay trigger DNS lookups from its socket reader thread.
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            return uri.getUserInfo() == null && uri.getHost() != null && scheme != null
                    && (scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"));
        } catch (RuntimeException exception) {
            return false;
        }
    }

    @FunctionalInterface
    interface MessageWriter {
        void write(DataOutputStream output) throws IOException;
    }

    private final class PeerLink implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream input;
        private final DataOutputStream output;
        private final UUID remoteId;
        private final SecretKey sendKey;
        private final SecretKey receiveKey;
        private final AtomicBoolean linkClosed = new AtomicBoolean();
        private final Object outboundLock = new Object();
        private byte[] pendingFrame;
        private byte[] pendingState;
        private long sendSequence;
        private int overwrittenRecords;
        private long receiveSequence;
        private long receiveWindowNanos;
        private long receiveWindowBytes;
        private int receiveWindowRecords;

        private PeerLink(Socket socket, DataInputStream input, DataOutputStream output,
                UUID remoteId, SecretKey sendKey, SecretKey receiveKey) {
            this.socket = socket;
            this.input = input;
            this.output = output;
            this.remoteId = remoteId;
            this.sendKey = sendKey;
            this.receiveKey = receiveKey;
        }

        private void start(boolean fromParent) {
            String suffix = remoteId.toString().substring(0, 8);
            Thread.ofVirtual().name("minescreen-web-peer-write-" + suffix)
                    .start(this::writeLoop);
            Thread.ofVirtual().name("minescreen-web-peer-read-" + suffix)
                    .start(() -> readLoop(fromParent));
        }

        private boolean send(byte[] message) {
            if (linkClosed.get() || message.length < 1 || message.length > MAX_MESSAGE_BYTES) {
                return false;
            }
            int type = message[0] & 0xFF;
            if (type != MESSAGE_FRAME && type != MESSAGE_STATE) return false;
            boolean tooSlow = false;
            synchronized (outboundLock) {
                if (linkClosed.get()) return false;
                if (type == MESSAGE_FRAME) {
                    if (pendingFrame != null) overwrittenRecords++;
                    pendingFrame = message;
                } else {
                    if (pendingState != null) overwrittenRecords++;
                    pendingState = message;
                }
                tooSlow = overwrittenRecords > Math.max(30,
                        MineScreenConfig.WEB_PEER_FPS.get() * 15);
                outboundLock.notifyAll();
            }
            if (tooSlow) close();
            return !tooSlow;
        }

        /** Writes from a bounded latest-state/latest-frame queue so a slow child cannot stall a relay. */
        private void writeLoop() {
            try {
                while (!closed && !linkClosed.get()) {
                    byte[] message;
                    synchronized (outboundLock) {
                        while (!closed && !linkClosed.get()
                                && pendingState == null && pendingFrame == null) {
                            outboundLock.wait();
                        }
                        if (closed || linkClosed.get()) break;
                        if (pendingState != null) {
                            message = pendingState;
                            pendingState = null;
                        } else {
                            message = pendingFrame;
                            pendingFrame = null;
                        }
                    }
                    byte[] encrypted = WebPeerCrypto.encrypt(sendKey, ++sendSequence, message);
                    output.writeInt(encrypted.length);
                    output.write(encrypted);
                    output.flush();
                    synchronized (outboundLock) {
                        overwrittenRecords = 0;
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (IOException | GeneralSecurityException ignored) {
            } finally {
                close();
            }
        }

        private void readLoop(boolean fromParent) {
            try {
                while (!closed && !linkClosed.get()) {
                    int length = input.readInt();
                    if (length <= WebPeerCrypto.TAG_BYTES
                            || length > MAX_MESSAGE_BYTES + WebPeerCrypto.TAG_BYTES
                            || !reserveInbound(length)) {
                        break;
                    }
                    byte[] encrypted = input.readNBytes(length);
                    if (encrypted.length != length) {
                        break;
                    }
                    byte[] message = WebPeerCrypto.decrypt(receiveKey,
                            ++receiveSequence, encrypted);
                    if (message.length < 1 || message.length > MAX_MESSAGE_BYTES) break;
                    if (fromParent) {
                        onDownstream(message);
                    } else {
                        // Direct sockets are frame-only. Any child-to-parent record is a protocol
                        // violation; commands and input must pass the Minecraft server's ACL gate.
                        break;
                    }
                }
            } catch (IOException | GeneralSecurityException ignored) {
            } finally {
                close();
                if (fromParent) {
                    synchronized (WebPeerSession.this) {
                        if (parent == this) parent = null;
                    }
                } else {
                    children.remove(remoteId, this);
                }
            }
        }

        private boolean reserveInbound(int bytes) {
            long now = System.nanoTime();
            if (receiveWindowNanos == 0L
                    || now - receiveWindowNanos >= TimeUnit.SECONDS.toNanos(1L)) {
                receiveWindowNanos = now;
                receiveWindowBytes = 0L;
                receiveWindowRecords = 0;
            }
            long byteLimit = Math.max(512L * 1_024L,
                    MineScreenConfig.WEB_PEER_MAX_UPLOAD_KBPS.get() * 1_024L / 8L * 2L);
            int recordLimit = Math.max(8, MineScreenConfig.WEB_PEER_FPS.get() * 3 + 3);
            if (receiveWindowBytes + bytes > byteLimit
                    || receiveWindowRecords >= recordLimit) return false;
            receiveWindowBytes += bytes;
            receiveWindowRecords++;
            return true;
        }

        @Override
        public void close() {
            if (!linkClosed.compareAndSet(false, true)) {
                return;
            }
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            synchronized (outboundLock) {
                pendingFrame = null;
                pendingState = null;
                outboundLock.notifyAll();
            }
        }
    }

    /** Avoids exposing WebPeerService's mutable listener while keeping session heartbeats cheap. */
    private static final class WebPeerServicePort {
        private static int port() {
            return WebPeerService.listenPort();
        }
    }

    private static UUID localPlayerId() {
        return Minecraft.getInstance().player == null
                ? null : Minecraft.getInstance().player.getUUID();
    }
}
