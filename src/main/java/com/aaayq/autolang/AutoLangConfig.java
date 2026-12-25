package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Settings file with size limits, symlink rejection and atomic replacement. */
public final class AutoLangConfig {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("autolang.json");
    private static final String OFFICIAL_API = "https://api.openai.com/v1/chat/completions";
    private static final int MAX_CONFIG_BYTES = 8192;

    public volatile boolean enabled = true;
    public volatile boolean translateServerMessages = false;
    public volatile String apiKey = "";
    public volatile String apiUrl = OFFICIAL_API;
    public volatile String model = "gpt-4o-mini";
    public volatile String targetLanguage = "Chinese (Simplified)";

    public void load() {
        try {
            if (Files.isSymbolicLink(FILE)) {
                throw new IOException("配置文件不能是符号链接");
            }
            if (!Files.isRegularFile(FILE)) return;
            long size = Files.size(FILE);
            if (size > MAX_CONFIG_BYTES) {
                throw new IOException("配置文件超过 8 KB 限制");
            }

            Map<String, Object> values = MiniJson.object(
                    MiniJson.parse(new String(Files.readAllBytes(FILE), StandardCharsets.UTF_8))
            );
            enabled = MiniJson.bool(values.get("enabled"), true);
            translateServerMessages = MiniJson.bool(values.get("translateServerMessages"), false);
            apiKey = limit(MiniJson.string(values.get("apiKey"), ""), 512);
            // Custom API destinations are intentionally disabled to prevent API-key exfiltration.
            apiUrl = OFFICIAL_API;
            model = limit(MiniJson.string(values.get("model"), "gpt-4o-mini"), 128);
            targetLanguage = limit(MiniJson.string(values.get("targetLanguage"), "Chinese (Simplified)"), 64);
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning("Could not load AutoLang configuration: " + error.getMessage());
        }
    }

    public synchronized void save() {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("enabled", Boolean.valueOf(enabled));
        values.put("translateServerMessages", Boolean.valueOf(translateServerMessages));
        values.put("apiKey", limit(apiKey, 512));
        values.put("apiUrl", OFFICIAL_API);
        values.put("model", limit(model, 128));
        values.put("targetLanguage", limit(targetLanguage, 64));

        Path temporary = null;
        try {
            Path directory = FILE.getParent();
            Files.createDirectories(directory);
            if (Files.isSymbolicLink(FILE)) {
                throw new IOException("配置文件不能是符号链接");
            }

            byte[] data = MiniJson.stringify(values).getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_CONFIG_BYTES) {
                throw new IOException("配置内容超过 8 KB 限制");
            }

            temporary = Files.createTempFile(directory, "autolang-", ".tmp");
            Files.write(temporary, data);
            restrictPermissions(temporary);

            try {
                Files.move(temporary, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
            temporary = null;
            restrictPermissions(FILE);
            apiUrl = OFFICIAL_API;
        } catch (IOException error) {
            AutoLangClient.LOGGER.warning("Could not save AutoLang configuration: " + error.getMessage());
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Best-effort cleanup of the temporary config.
                }
            }
        }
    }

    private static String limit(String value, int maximum) {
        if (value == null) return "";
        return value.length() > maximum ? value.substring(0, maximum) : value;
    }

    private static void restrictPermissions(Path path) {
        try {
            Files.setPosixFilePermissions(path, EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE
            ));
        } catch (UnsupportedOperationException ignored) {
            // Windows and filesystems without POSIX permissions use platform ACLs.
        } catch (IOException error) {
            AutoLangClient.LOGGER.warning("Could not restrict config permissions: " + error.getMessage());
        }
    }
}
