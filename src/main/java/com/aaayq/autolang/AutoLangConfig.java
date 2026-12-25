package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Stores AutoLang settings in Fabric's standard config directory. */
public final class AutoLangConfig {
    private static final Path FILE =
            FabricLoader.getInstance().getConfigDir().resolve("autolang.json");
    private static final int MAX_CONFIG_BYTES = 8192;
    private volatile String lastSaveError = "";

    public volatile boolean translatePlayerMessages = true;
    public volatile boolean translateServerMessages = false;
    public volatile String apiKey = "";
    public volatile String apiUrl =
            "https://api.openai.com/v1/chat/completions";
    public volatile String model = "gpt-4o-mini";
    public volatile String targetLanguage = "Chinese (Simplified)";

    public void load() {
        try {
            if (Files.isSymbolicLink(FILE)) {
                throw new IOException("配置文件不能是符号链接");
            }
            if (!Files.isRegularFile(FILE)) {
                return;
            }

            long size = Files.size(FILE);
            if (size > MAX_CONFIG_BYTES) {
                throw new IOException("配置文件超过 8 KB 限制");
            }

            Map<String, Object> values = MiniJson.object(
                    MiniJson.parse(new String(
                            Files.readAllBytes(FILE), StandardCharsets.UTF_8))
            );

            boolean legacyEnabled =
                    MiniJson.bool(values.get("enabled"), true);
            boolean players = MiniJson.bool(
                    values.get("translatePlayerMessages"), legacyEnabled);
            boolean server = MiniJson.bool(
                    values.get("translateServerMessages"), false);
            String key = readString(values, "apiKey", "", 512);
            String url = readString(values, "apiUrl",
                    "https://api.openai.com/v1/chat/completions", 512);
            String selectedModel = readString(
                    values, "model", "gpt-4o-mini", 128);
            String language = readString(
                    values, "targetLanguage", "Chinese (Simplified)", 64);

            translatePlayerMessages = players;
            translateServerMessages = server;
            apiKey = key;
            apiUrl = url;
            model = selectedModel;
            targetLanguage = language;
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning(
                    "Could not load AutoLang configuration: "
                            + error.getMessage());
        }
    }

    public synchronized boolean save() {
        Map<String, Object> values = new LinkedHashMap<String, Object>();
        values.put("translatePlayerMessages",
                Boolean.valueOf(translatePlayerMessages));
        values.put("translateServerMessages",
                Boolean.valueOf(translateServerMessages));
        values.put("apiKey", bounded(apiKey, 512));
        values.put("apiUrl", bounded(apiUrl, 512));
        values.put("model", bounded(model, 128));
        values.put("targetLanguage", bounded(targetLanguage, 64));

        Path temporary = null;
        try {
            Path directory = FILE.getParent();
            Files.createDirectories(directory);

            if (Files.isSymbolicLink(FILE)) {
                throw new IOException("配置文件不能是符号链接");
            }

            byte[] data = MiniJson.stringify(values)
                    .getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_CONFIG_BYTES) {
                throw new IOException("配置内容超过 8 KB 限制");
            }

            temporary = Files.createTempFile(
                    directory, "autolang-", ".tmp");
            Files.write(temporary, data);
            restrictPermissions(temporary);

            try {
                Files.move(temporary, FILE,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicError) {
                // Retry without ATOMIC_MOVE for Windows and unsupported filesystems.
                try {
                    Files.move(temporary, FILE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException fallbackError) {
                    fallbackError.addSuppressed(atomicError);
                    throw fallbackError;
                }
            }

            temporary = null;
            restrictPermissions(FILE);
            lastSaveError = "";
            return true;
        } catch (IOException error) {
            lastSaveError = error.getClass().getSimpleName() + ": "
                    + String.valueOf(error.getMessage());
            AutoLangClient.LOGGER.warning(
                    "Could not save AutoLang configuration to "
                            + FILE.toAbsolutePath() + ": "
                            + error.getClass().getSimpleName() + ": "
                            + error.getMessage());
            return false;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Best-effort cleanup.
                }
            }
        }
    }

    public static Path getConfigFile() {
        return FILE;
    }

    public String getLastSaveError() {
        return lastSaveError;
    }

    private static String readString(
            Map<String, Object> values, String name,
            String fallback, int maximum) throws IOException {
        Object value = values.get(name);
        if (!(value instanceof String)) {
            return fallback;
        }

        String text = ((String) value).trim();
        if (text.length() > maximum) {
            throw new IOException(name + " 超过长度限制");
        }
        return text;
    }

    private static String bounded(String value, int maximum) {
        String text = value == null ? "" : value.trim();
        if (text.length() > maximum) {
            throw new IllegalArgumentException(
                    "设置字段超过长度限制：" + maximum);
        }
        return text;
    }

    private static void restrictPermissions(Path path) {
        try {
            Files.setPosixFilePermissions(path, EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE));
        } catch (UnsupportedOperationException ignored) {
            // Windows uses the existing user account's file permissions.
        } catch (IOException error) {
            AutoLangClient.LOGGER.warning(
                    "Could not restrict config permissions: "
                            + error.getMessage());
        }
    }
}
