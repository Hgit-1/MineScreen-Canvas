package dev.minescreen.client.vnc;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.logging.LogUtils;
import dev.minescreen.MineScreenClientConfig;
import dev.minescreen.util.AtomicFileIO;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

/**
 * Client-local VNC secrets. This file is never read by common/server code and credentials are
 * never included in a payload. Persistence is opt-in because classic RFB authentication itself is
 * not a secure password transport; users should protect the config directory and prefer a TLS
 * tunnel.
 */
public final class VncCredentialStore {
    private static final int MAX_CREDENTIALS = 1_024;
    private static final long MAX_CREDENTIAL_FILE_BYTES = 1_024L * 1_024L;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final java.lang.reflect.Type TYPE = new TypeToken<Map<String, Credential>>() {
    }.getType();
    private static Map<String, Credential> credentials;

    private VncCredentialStore() {
    }

    public static synchronized Credential get(UUID groupId) {
        ensureLoaded();
        return credentials.getOrDefault(groupId.toString(), new Credential("", ""));
    }

    public static synchronized void put(UUID groupId, Credential credential) {
        ensureLoaded();
        if (!credentials.containsKey(groupId.toString())
                && credentials.size() >= MAX_CREDENTIALS) return;
        credentials.put(groupId.toString(), credential == null ? new Credential("", "") : credential);
        if (MineScreenClientConfig.REMEMBER_VNC_CREDENTIALS.get()) save();
    }

    public static synchronized void migrate(UUID oldGroupId, UUID newGroupId) {
        ensureLoaded();
        if (!credentials.containsKey(newGroupId.toString())) {
            Credential credential = credentials.remove(oldGroupId.toString());
            if (credential != null) {
                credentials.put(newGroupId.toString(), credential);
                if (MineScreenClientConfig.REMEMBER_VNC_CREDENTIALS.get()) save();
            }
        }
    }

    private static void ensureLoaded() {
        if (credentials != null) {
            return;
        }
        credentials = new HashMap<>();
        Path path = path();
        AtomicFileIO.restrictToOwner(path);
        AtomicFileIO.restrictToOwner(AtomicFileIO.backup(path));
        AtomicFileIO.restrictToOwner(legacyPath());
        if (!MineScreenClientConfig.REMEMBER_VNC_CREDENTIALS.get()) return;
        for (Path source : List.of(path, AtomicFileIO.backup(path), legacyPath())) {
            if (!Files.isRegularFile(source, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
            try (Reader reader = Files.newBufferedReader(source)) {
                if (Files.size(source) > MAX_CREDENTIAL_FILE_BYTES) {
                    throw new IOException("VNC credential document exceeds 1 MiB");
                }
                Map<String, Credential> loaded = GSON.fromJson(reader, TYPE);
                if (loaded == null) throw new IOException("Empty credential document");
                for (Map.Entry<String, Credential> entry : loaded.entrySet()) {
                    if (credentials.size() >= MAX_CREDENTIALS) break;
                    try {
                        UUID.fromString(entry.getKey());
                        credentials.put(entry.getKey(), entry.getValue() == null
                                ? new Credential("", "") : entry.getValue());
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                if (!loaded.isEmpty() && credentials.isEmpty()) {
                    throw new IOException("Credential document contains no valid screen ids");
                }
                if (!source.equals(path)) {
                    LOGGER.warn("Recovered MineScreen VNC credentials from {}", source);
                    save(!source.equals(AtomicFileIO.backup(path)));
                }
                return;
            } catch (IOException | RuntimeException exception) {
                LOGGER.warn("Unable to read MineScreen VNC credentials from {}", source,
                        exception);
            }
        }
    }

    private static void save() {
        save(true);
    }

    private static void save(boolean keepBackup) {
        Path path = path();
        try {
            Files.createDirectories(path.getParent());
            byte[] document = GSON.toJson(credentials, TYPE).getBytes(StandardCharsets.UTF_8);
            if (document.length > MAX_CREDENTIAL_FILE_BYTES) {
                throw new IOException("VNC credential document exceeds 1 MiB");
            }
            AtomicFileIO.writeBytes(path, document, keepBackup, true);
        } catch (IOException exception) {
            LOGGER.error("Unable to save MineScreen VNC credentials to {}", path, exception);
        }
    }

    private static Path path() {
        return Minecraft.getInstance().gameDirectory.toPath()
                .resolve("config/minescreen-vnc-credentials.json");
    }

    private static Path legacyPath() {
        return Minecraft.getInstance().gameDirectory.toPath()
                .resolve("config/webdisplays-vnc-credentials.json");
    }

    public record Credential(String username, String password) {
        public Credential {
            username = limit(username, 256);
            password = limit(password, 256);
        }

        private static String limit(String value, int maximum) {
            if (value == null) return "";
            return value.length() <= maximum ? value : value.substring(0, maximum);
        }
    }
}
