package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** Portable configuration storage using Fabric Loader's config directory. */
public final class AutoLangConfig {
    private static final String FILE_NAME = "autolang.json";
    private static final int MAX_CONFIG_BYTES = 8192;
    private volatile String lastSaveError = "";

    public volatile boolean translatePlayerMessages = true;
    public volatile boolean translateServerMessages = false;
    public volatile String apiKey = "";
    public volatile String apiUrl = "https://api.openai.com/v1/chat/completions";
    public volatile String model = "gpt-4o-mini";
    public volatile String targetLanguage = "Chinese (Simplified)";

    private static Path configFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    public void load() {
        Path file = configFile();
        try {
            AutoLangClient.LOGGER.info("Loading AutoLang configuration from " + file.toAbsolutePath());
            if (Files.isSymbolicLink(file)) {
                throw new IOException("配置文件不能是符号链接");
            }
            if (!Files.isRegularFile(file)) {
                return;
            }
            long size = Files.size(file);
            if (size > MAX_CONFIG_BYTES) {
                throw new IOException("配置文件超过 8 KB 限制");
            }

            Map<String, Object> values = MiniJson.object(MiniJson.parse(
                    new String(Files.readAllBytes(file), StandardCharsets.UTF_8)));
            boolean legacyEnabled = MiniJson.bool(values.get("enabled"), true);
            boolean players = MiniJson.bool(values.get("translatePlayerMessages"), legacyEnabled);
            boolean server = MiniJson.bool(values.get("translateServerMessages"), false);

            translatePlayerMessages = players;
            translateServerMessages = server;
            apiKey = readString(values, "apiKey", "", 512);
            apiUrl = readString(values, "apiUrl", "https://api.openai.com/v1/chat/completions", 512);
            model = readString(values, "model", "gpt-4o-mini", 128);
            targetLanguage = readString(values, "targetLanguage", "Chinese (Simplified)", 64);
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning("Could not load AutoLang configuration from "
                    + file.toAbsolutePath() + ": " + describe(error));
        }
    }

    public synchronized boolean save() {
        Path file = configFile();
        Path temporary = null;
        try {
            Path directory = file.getParent();
            if (directory == null) {
                throw new IOException("Fabric config directory is unavailable");
            }
            Files.createDirectories(directory);
            if (Files.isSymbolicLink(file)) {
                throw new IOException("配置文件不能是符号链接");
            }

            Map<String, Object> values = new LinkedHashMap<String, Object>();
            values.put("translatePlayerMessages", Boolean.valueOf(translatePlayerMessages));
            values.put("translateServerMessages", Boolean.valueOf(translateServerMessages));
            values.put("apiKey", bounded(apiKey, 512));
            values.put("apiUrl", bounded(apiUrl, 512));
            values.put("model", bounded(model, 128));
            values.put("targetLanguage", bounded(targetLanguage, 64));

            byte[] data = MiniJson.stringify(values).getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_CONFIG_BYTES) {
                throw new IOException("配置内容超过 8 KB 限制");
            }

            IOException stagedWriteError = null;
            try {
                temporary = Files.createTempFile(directory, "autolang-", ".tmp");
                Files.write(temporary, data);

                try {
                    Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                    temporary = null;
                } catch (IOException atomicError) {
                    try {
                        Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                        temporary = null;
                    } catch (IOException moveError) {
                        try {
                            Files.copy(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                            Files.deleteIfExists(temporary);
                            temporary = null;
                        } catch (IOException copyError) {
                            copyError.addSuppressed(moveError);
                            copyError.addSuppressed(atomicError);
                            throw copyError;
                        }
                    }
                }
            } catch (IOException stagedError) {
                stagedWriteError = stagedError;
            }

            // Direct writing is also attempted when temporary-file creation itself fails.
            // This avoids making temporary-file support a prerequisite for saving settings.
            if (stagedWriteError != null) {
                try {
                    Files.write(file, data,
                            java.nio.file.StandardOpenOption.CREATE,
                            java.nio.file.StandardOpenOption.TRUNCATE_EXISTING,
                            java.nio.file.StandardOpenOption.WRITE);
                    if (temporary != null) {
                        Files.deleteIfExists(temporary);
                        temporary = null;
                    }
                } catch (IOException directWriteError) {
                    directWriteError.addSuppressed(stagedWriteError);
                    throw directWriteError;
                }
            }

            // Verify the persisted file before reporting success to the settings screen.
            if (!Files.isRegularFile(file) || Files.size(file) != data.length
                    || !java.util.Arrays.equals(Files.readAllBytes(file), data)) {
                throw new IOException("保存后内容校验失败；文件可能被安全软件拦截或修改");
            }
            lastSaveError = "";
            AutoLangClient.LOGGER.info("Saved AutoLang configuration to " + file.toAbsolutePath());
            return true;
        } catch (Exception error) {
            lastSaveError = describe(error);
            AutoLangClient.LOGGER.warning("Could not save AutoLang configuration to "
                    + file.toAbsolutePath() + ": " + lastSaveError);
            return false;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Best-effort temporary-file cleanup.
                }
            }
        }
    }

    public static Path getConfigFile() {
        return configFile();
    }

    public String getLastSaveError() {
        return lastSaveError;
    }

    private static String readString(Map<String, Object> values, String name,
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
            throw new IllegalArgumentException("设置字段超过长度限制：" + maximum);
        }
        return text;
    }

    private static String describe(Exception error) {
        String message = error.getMessage();
        return error.getClass().getSimpleName() + ": "
                + (message == null || message.trim().isEmpty() ? "无详细信息" : message);
    }
}
