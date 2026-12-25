package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Map;

/** Read-only configuration loader with lightweight live file monitoring. */
public final class AutoLangConfig {
    private static final String FILE_NAME = "autolang.json";
    private static final int MAX_CONFIG_BYTES = 8192;
    private static final String DEFAULT_LANGUAGE = "Chinese (Simplified)";
    private volatile byte[] loadedFingerprint;

    public volatile boolean translatePlayerMessages = true;
    public volatile boolean translateServerMessages = false;
    public volatile String apiKey = "";
    public volatile String apiUrl = "";
    public volatile String model = "";
    public volatile String protocol = "openai";
    public volatile String targetLanguage = DEFAULT_LANGUAGE;

    private static Path configFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** Loads the complete file before publishing any setting. Never writes files. */
    public synchronized void load() {
        Path file = configFile();
        try {
            if (Files.isSymbolicLink(file)) {
                throw new IOException("配置文件不能是符号链接");
            }
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                resetDefaults();
                loadedFingerprint = null;
                return;
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("配置路径不是普通文件");
            }
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length > MAX_CONFIG_BYTES) {
                throw new IOException("配置文件超过 8 KB 限制");
            }
            String json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            Map<String, Object> values = MiniJson.object(MiniJson.parse(json));

            boolean legacyEnabled = MiniJson.bool(values.get("enabled"), true);
            boolean players = MiniJson.bool(values.get("translatePlayerMessages"), legacyEnabled);
            boolean server = MiniJson.bool(values.get("translateServerMessages"), false);
            String key = readString(values, "apiKey", "", 512);
            String url = readString(values, "apiUrl", "", 512);
            String modelValue = readString(values, "model", "", 128);
            String protocolValue = readString(values, "protocol", "openai", 32)
                    .toLowerCase(java.util.Locale.ROOT);
            String language = readString(values, "targetLanguage", DEFAULT_LANGUAGE, 64);

            if (!"openai".equals(protocolValue) && !"anthropic".equals(protocolValue)) {
                throw new IOException("protocol 只支持 openai 或 anthropic");
            }

            translatePlayerMessages = players;
            translateServerMessages = server;
            apiKey = key;
            apiUrl = url;
            model = modelValue;
            protocol = protocolValue;
            targetLanguage = language;
            loadedFingerprint = fingerprint(bytes);
            AutoLangClient.LOGGER.info("Loaded AutoLang configuration: " + file.toAbsolutePath());
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning("Could not load AutoLang configuration: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    /** Re-reads only when the file contents change. Called once per second. */
    public synchronized void reloadIfChanged() {
        Path file = configFile();
        try {
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                if (loadedFingerprint != null) {
                    resetDefaults();
                    loadedFingerprint = null;
                    AutoLangClient.LOGGER.info("AutoLang configuration was removed; defaults are active.");
                }
                return;
            }
            if (Files.isSymbolicLink(file) || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
            long size = Files.size(file);
            if (size > MAX_CONFIG_BYTES) {
                return;
            }
            byte[] bytes = Files.readAllBytes(file);
            byte[] current = fingerprint(bytes);
            if (!MessageDigest.isEqual(current, loadedFingerprint == null ? new byte[0] : loadedFingerprint)) {
                load();
            }
        } catch (Exception error) {
            AutoLangClient.LOGGER.warning("Could not monitor AutoLang configuration: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    private void resetDefaults() {
        translatePlayerMessages = true;
        translateServerMessages = false;
        apiKey = "";
        apiUrl = "";
        model = "";
        protocol = "openai";
        targetLanguage = DEFAULT_LANGUAGE;
    }

    private static String readString(Map<String, Object> values, String name,
                                     String fallback, int maximum) throws IOException {
        Object value = values.get(name);
        if (!(value instanceof String)) return fallback;
        String text = ((String) value).trim();
        if (text.length() > maximum) throw new IOException(name + " 超过长度限制");
        return text;
    }

    private static byte[] fingerprint(byte[] bytes) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    public static Path getConfigFile() {
        return configFile();
    }
}
