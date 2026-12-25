package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Portable configuration storage using Fabric Loader's config directory. */
public final class AutoLangConfig {
    private static final String FILE_NAME = "autolang.json";
    private static final int MAX_CONFIG_BYTES = 8192;
    private static final String DEFAULT_API_URL =
            "https://api.openai.com/v1/chat/completions";
    private static final String DEFAULT_MODEL = "gpt-4o-mini";
    private static final String DEFAULT_LANGUAGE = "Chinese (Simplified)";

    private volatile String lastSaveError = "";

    public volatile boolean translatePlayerMessages = true;
    public volatile boolean translateServerMessages = false;
    public volatile String apiKey = "";
    public volatile String apiUrl = DEFAULT_API_URL;
    public volatile String model = DEFAULT_MODEL;
    public volatile String targetLanguage = DEFAULT_LANGUAGE;

    private static Path configFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** Loads the complete file before changing any live settings. */
    public void load() {
        Path file = configFile();
        try {
            AutoLangClient.LOGGER.info(
                    "Loading AutoLang configuration from " + file.toAbsolutePath());

            if (Files.isSymbolicLink(file)) {
                throw new IOException("配置文件不能是符号链接");
            }
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                // Create a complete default config on the first launch.
                if (save()) {
                    AutoLangClient.LOGGER.info(
                            "Created default AutoLang configuration at "
                                    + file.toAbsolutePath());
                } else {
                    AutoLangClient.LOGGER.severe(
                            "Could not create the initial AutoLang configuration at "
                                    + file.toAbsolutePath() + ": " + lastSaveError);
                }
                return;
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("配置路径已存在，但不是普通文件");
            }

            long size = Files.size(file);
            if (size > MAX_CONFIG_BYTES) {
                throw new IOException("配置文件超过 8 KB 限制");
            }

            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length > MAX_CONFIG_BYTES) {
                throw new IOException("配置文件超过 8 KB 限制");
            }
            String json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();

            Map<String, Object> values = MiniJson.object(MiniJson.parse(json));
            boolean legacyEnabled = MiniJson.bool(values.get("enabled"), true);

            boolean loadedPlayers = MiniJson.bool(
                    values.get("translatePlayerMessages"), legacyEnabled);
            boolean loadedServer = MiniJson.bool(
                    values.get("translateServerMessages"), false);
            String loadedApiKey = readString(values, "apiKey", "", 512);
            String loadedApiUrl = readString(
                    values, "apiUrl", DEFAULT_API_URL, 512);
            String loadedModel = readString(values, "model", DEFAULT_MODEL, 128);
            String loadedLanguage = readString(
                    values, "targetLanguage", DEFAULT_LANGUAGE, 64);

            // Commit only after every field has passed validation.
            translatePlayerMessages = loadedPlayers;
            translateServerMessages = loadedServer;
            apiKey = loadedApiKey;
            apiUrl = loadedApiUrl;
            model = loadedModel;
            targetLanguage = loadedLanguage;
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning(
                    "Could not load AutoLang configuration from "
                            + file.toAbsolutePath() + ": " + describe(error));
        }
    }

    /** Saves the current live settings. */
    public boolean save() {
        return saveSettings(
                translatePlayerMessages,
                translateServerMessages,
                apiKey,
                apiUrl,
                model,
                targetLanguage);
    }

    /**
     * Persists a complete candidate configuration and publishes it to the
     * running mod only after the saved bytes have been verified.
     */
    public synchronized boolean saveSettings(
            boolean players,
            boolean server,
            String candidateApiKey,
            String candidateApiUrl,
            String candidateModel,
            String candidateLanguage) {
        Path file = configFile();
        try {
            String savedApiKey = bounded(candidateApiKey, 512);
            String savedApiUrl = bounded(candidateApiUrl, 512);
            String savedModel = bounded(candidateModel, 128);
            String savedLanguage = bounded(candidateLanguage, 64);

            Map<String, Object> values = new LinkedHashMap<String, Object>();
            values.put("translatePlayerMessages", Boolean.valueOf(players));
            values.put("translateServerMessages", Boolean.valueOf(server));
            values.put("apiKey", savedApiKey);
            values.put("apiUrl", savedApiUrl);
            values.put("model", savedModel);
            values.put("targetLanguage", savedLanguage);

            byte[] data = MiniJson.stringify(values)
                    .getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_CONFIG_BYTES) {
                throw new IOException("配置内容超过 8 KB 限制");
            }

            writeConfigFile(file, data);

            // The in-memory state changes only after disk verification succeeds.
            translatePlayerMessages = players;
            translateServerMessages = server;
            apiKey = savedApiKey;
            apiUrl = savedApiUrl;
            model = savedModel;
            targetLanguage = savedLanguage;
            lastSaveError = "";

            AutoLangClient.LOGGER.info(
                    "Saved AutoLang configuration to " + file.toAbsolutePath());
            return true;
        } catch (Exception error) {
            lastSaveError = describe(error);
            AutoLangClient.LOGGER.warning(
                    "Could not save AutoLang configuration to "
                            + file.toAbsolutePath() + ": " + lastSaveError);
            return false;
        }
    }

    /**
     * Cross-platform file writer. The temporary file is created beside the
     * target so moves stay on the same filesystem. A direct-write fallback is
     * retained for filesystems that reject temporary-file operations.
     */
    static void writeConfigFile(Path file, byte[] data) throws IOException {
        if (file == null || data == null) {
            throw new IOException("配置文件路径或内容为空");
        }

        Path target = file.toAbsolutePath().normalize();
        Path directory = target.getParent();
        if (directory == null) {
            throw new IOException("Fabric config directory is unavailable");
        }

        Files.createDirectories(directory);
        if (Files.isSymbolicLink(target)) {
            throw new IOException("配置文件不能是符号链接");
        }

        Path temporary = null;
        IOException stagedFailure = null;
        try {
            temporary = Files.createTempFile(directory, "autolang-", ".tmp");
            writeBytes(temporary, data);

            try {
                Files.move(
                        temporary,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
                temporary = null;
            } catch (IOException atomicFailure) {
                try {
                    Files.move(
                            temporary,
                            target,
                            StandardCopyOption.REPLACE_EXISTING);
                    temporary = null;
                } catch (IOException replaceFailure) {
                    replaceFailure.addSuppressed(atomicFailure);
                    throw replaceFailure;
                }
            }
        } catch (IOException error) {
            stagedFailure = error;
        }

        try {
            if (stagedFailure != null) {
                if (Files.isSymbolicLink(target)) {
                    throw new IOException("配置文件不能是符号链接");
                }
                try {
                    writeBytes(target, data);
                } catch (IOException directFailure) {
                    directFailure.addSuppressed(stagedFailure);
                    throw directFailure;
                }
            }

            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(target) != data.length
                    || !Arrays.equals(Files.readAllBytes(target), data)) {
                throw new IOException("保存后内容校验失败");
            }
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // Temporary-file cleanup must not hide the save result.
                }
            }
        }
    }

    private static void writeBytes(Path path, byte[] data) throws IOException {
        try (FileChannel channel = FileChannel.open(
                path,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(data);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }

    public static Path getConfigFile() {
        return configFile();
    }

    public String getLastSaveError() {
        return lastSaveError;
    }

    private static String readString(
            Map<String, Object> values,
            String name,
            String fallback,
            int maximum) throws IOException {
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

    private static String describe(Exception error) {
        String message = error.getMessage();
        return error.getClass().getSimpleName() + ": "
                + (message == null || message.trim().isEmpty()
                ? "无详细信息" : message);
    }
}
