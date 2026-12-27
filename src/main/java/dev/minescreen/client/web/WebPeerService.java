package dev.minescreen.client.web;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.mojang.logging.LogUtils;
import dev.minescreen.MineScreenConfig;
import dev.minescreen.ScreenGroup;
import dev.minescreen.network.WebPeerDirectoryPayload;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

/** Owns the one process-wide direct TCP listener used by all distributed WEB sessions. */
public final class WebPeerService {
    static final int MAGIC = 0x4D535750; // MSWP
    static final int VERSION = 2;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_PENDING_DIRECTORIES = 64;
    private static final Map<UUID, WebPeerSession> SESSIONS = new HashMap<>();
    private static final Map<UUID, WebPeerDirectoryPayload> PENDING = new LinkedHashMap<>();
    private static final Set<Socket> HANDSHAKING = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger HANDSHAKE_THREAD_ID = new AtomicInteger();
    private static ServerSocket listener;
    private static Thread acceptThread;
    private static ThreadPoolExecutor handshakeExecutor;
    private static int listenPort;

    private WebPeerService() {
    }

    static synchronized int listenPort() {
        return listenPort;
    }

    static synchronized WebPeerSession open(ScreenGroup group, McefBrowserSession browser) {
        if (!MineScreenConfig.WEB_PEER_DISTRIBUTION.get()
                || dev.minescreen.client.ClientSecurityPolicy.unrestrictedSingleplayer()) {
            return null;
        }
        if (!ensureListener()) {
            return null;
        }
        WebPeerSession session = new WebPeerSession(group, browser);
        WebPeerSession replaced = SESSIONS.put(group.groupId(), session);
        if (replaced != null) {
            replaced.shutdown();
        }
        WebPeerDirectoryPayload pending = PENDING.remove(group.groupId());
        if (pending != null) {
            session.updateDirectory(pending);
        }
        dev.minescreen.client.network.ClientNetworkState.sendWebPeerAnnouncement(
                group, listenPort, true);
        return session;
    }

    static synchronized void close(WebPeerSession session, ScreenGroup group) {
        if (SESSIONS.remove(group.groupId(), session)) {
            dev.minescreen.client.network.ClientNetworkState.sendWebPeerAnnouncement(
                    group, listenPort, false);
        }
        session.shutdown();
    }

    public static void acceptDirectory(WebPeerDirectoryPayload directory) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            synchronized (WebPeerService.class) {
                WebPeerSession session = SESSIONS.get(directory.screenId());
                if (session == null) {
                    if (!PENDING.containsKey(directory.screenId())
                            && PENDING.size() >= MAX_PENDING_DIRECTORIES) {
                        PENDING.remove(PENDING.keySet().iterator().next());
                    }
                    PENDING.put(directory.screenId(), directory);
                } else {
                    session.updateDirectory(directory);
                }
            }
        });
    }

    public static void acceptAction(dev.minescreen.network.WebPeerActionPayload payload) {
        Minecraft.getInstance().execute(() -> {
            WebPeerSession session;
            synchronized (WebPeerService.class) {
                session = SESSIONS.get(payload.screenId());
            }
            if (session != null && session.root()
                    && session.matches(payload.dimension(), payload.master())) {
                session.acceptServerAction(payload.message());
            }
        });
    }

    public static synchronized void shutdown() {
        for (WebPeerSession session : SESSIONS.values()) {
            session.shutdown();
        }
        SESSIONS.clear();
        PENDING.clear();
        if (listener != null) {
            try {
                listener.close();
            } catch (IOException ignored) {
            }
        }
        listener = null;
        acceptThread = null;
        listenPort = 0;
        HANDSHAKING.forEach(WebPeerService::closeQuietly);
        HANDSHAKING.clear();
        ThreadPoolExecutor executor = handshakeExecutor;
        handshakeExecutor = null;
        if (executor != null) {
            List<Runnable> queued = executor.shutdownNow();
            for (Runnable runnable : queued) {
                if (runnable instanceof HandshakeTask task) task.close();
            }
        }
    }

    private static boolean ensureListener() {
        if (listener != null && !listener.isClosed()) {
            return true;
        }
        ServerSocket server = null;
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(MineScreenConfig.WEB_PEER_LISTEN_PORT.get()));
            ThreadPoolExecutor executor = new ThreadPoolExecutor(2, 4, 30L, TimeUnit.SECONDS,
                    new ArrayBlockingQueue<>(32), runnable -> {
                        Thread thread = new Thread(runnable, "minescreen-web-peer-handshake-"
                                + HANDSHAKE_THREAD_ID.incrementAndGet());
                        thread.setDaemon(true);
                        return thread;
                    });
            executor.allowCoreThreadTimeOut(true);
            listener = server;
            handshakeExecutor = executor;
            listenPort = server.getLocalPort();
            ServerSocket boundServer = server;
            acceptThread = new Thread(() -> acceptLoop(boundServer, executor),
                    "minescreen-web-peer-listener");
            acceptThread.setDaemon(true);
            acceptThread.start();
            return true;
        } catch (IOException exception) {
            LOGGER.error("Unable to open MineScreen WEB peer listener", exception);
            if (server != null) {
                try {
                    server.close();
                } catch (IOException ignored) {
                }
            }
            listener = null;
            listenPort = 0;
            return false;
        }
    }

    private static void acceptLoop(ServerSocket server, ThreadPoolExecutor executor) {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                HANDSHAKING.add(socket);
                try {
                    executor.execute(new HandshakeTask(socket));
                } catch (RejectedExecutionException exception) {
                    HANDSHAKING.remove(socket);
                    closeQuietly(socket);
                }
            } catch (IOException exception) {
                if (!server.isClosed()) {
                    LOGGER.debug("Rejected MineScreen WEB peer connection", exception);
                }
            }
        }
    }

    private static void handleHandshake(Socket socket) {
        boolean accepted = false;
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5_000);
            DataInputStream input = new DataInputStream(
                    new BufferedInputStream(socket.getInputStream()));
            int magic = input.readInt();
            int version = input.readUnsignedByte();
            UUID screenId = new UUID(input.readLong(), input.readLong());
            UUID playerId = new UUID(input.readLong(), input.readLong());
            byte[] clientNonce = input.readNBytes(WebPeerCrypto.NONCE_BYTES);
            byte[] proof = input.readNBytes(WebPeerCrypto.PROOF_BYTES);
            WebPeerSession session;
            synchronized (WebPeerService.class) {
                session = SESSIONS.get(screenId);
            }
            accepted = magic == MAGIC && version == VERSION
                    && clientNonce.length == WebPeerCrypto.NONCE_BYTES
                    && proof.length == WebPeerCrypto.PROOF_BYTES && session != null
                    && session.accept(socket, input, playerId, clientNonce, proof);
        } catch (IOException | RuntimeException exception) {
            LOGGER.debug("Rejected MineScreen WEB peer handshake", exception);
        } finally {
            HANDSHAKING.remove(socket);
            if (!accepted) closeQuietly(socket);
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    private record HandshakeTask(Socket socket) implements Runnable {
        @Override
        public void run() {
            handleHandshake(socket);
        }

        private void close() {
            HANDSHAKING.remove(socket);
            closeQuietly(socket);
        }
    }
}
