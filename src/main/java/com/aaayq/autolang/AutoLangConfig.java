package com.aaayq.autolang;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Read-only configuration loader.
 * Immutable snapshots prevent requests from seeing mixed config versions.
 */
public final class AutoLangConfig {
    private static final Logger LOGGER = Logger.getLogger("AutoLang");
    private static final String FILE_NAME = "autolang.json";
    private static final int MAX_CONFIG_BYTES = 8192;
    private static final String DEFAULT_LANGUAGE = "Chinese (Simplified)";

    private final Path file;
    private volatile Settings current = Settings.defaults();
    private volatile byte[] lastAttemptedFingerprint;
    private volatile String loadState = "missing";
    private volatile String lastLoadError = "";

    public AutoLangConfig() {
        this(FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME));
    }

    /** Package-private path injection keeps storage behavior testable without Fabric startup. */
    AutoLangConfig(Path file) {
        if (file == null) throw new IllegalArgumentException("Configuration path cannot be null");
        this.file = file.toAbsolutePath().normalize();
    }

    public Settings snapshot() { return current; }
    public String getLoadState() { return loadState; }
    public String getLastLoadError() { return lastLoadError; }
    public Path getConfigPath() { return file; }
    public static Path getConfigFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** Loads manually or during startup. Never creates, writes, or deletes files. */
    public synchronized void load() {
        try {
            if (Files.isSymbolicLink(file)) {
                lastAttemptedFingerprint = null;
                throw new IOException("配置文件不能是符号链接");
            }
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                resetToDefaults();
                return;
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                lastAttemptedFingerprint = null;
                throw new IOException("配置路径不是普通文件");
            }

            long size = Files.size(file);
            if (size > MAX_CONFIG_BYTES) {
                lastAttemptedFingerprint = oversizedFingerprint(
                        size, Files.getLastModifiedTime(file));
                throw new IOException("配置文件超过 8 KB 限制");
            }

            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length > MAX_CONFIG_BYTES) {
                lastAttemptedFingerprint = oversizedFingerprint(
                        bytes.length, Files.getLastModifiedTime(file));
                throw new IOException("配置文件超过 8 KB 限制");
            }

            byte[] fingerprint = fingerprint(bytes);
            // Failed parse attempts are remembered to avoid repeating every tick.
            lastAttemptedFingerprint = fingerprint;

            String json = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            Map<String, Object> values = MiniJson.object(MiniJson.parse(json));

            boolean legacyEnabled = readBoolean(values, "enabled", true);
            boolean players = readBoolean(
                    values, "translatePlayerMessages", legacyEnabled);
            boolean server = readBoolean(values, "translateServerMessages", false);
            String key = readString(values, "apiKey", "", 512);
            String url = readString(values, "apiUrl", "", 512);
            String model = readString(values, "model", "", 128);
            String protocol = readString(values, "protocol", "openai", 32)
                    .toLowerCase(java.util.Locale.ROOT);
            String language = readString(
                    values, "targetLanguage", DEFAULT_LANGUAGE, 64);
            int hudX = readInt(values, "hudX", 8, 0, 4096);
            int hudY = readInt(values, "hudY", 8, 0, 4096);

            if (!"openai".equals(protocol) && !"anthropic".equals(protocol)) {
                throw new IOException("protocol 只支持 openai 或 anthropic");
            }
            if (containsHeaderControl(key)) {
                throw new IOException("apiKey 包含不允许的控制字符");
            }
            if (containsHeaderControl(model)) {
                throw new IOException("model 包含不允许的控制字符");
            }

            current = new Settings(players, server, key, url, model, protocol, language, hudX, hudY);
            loadState = "loaded";
            lastLoadError = "";
            LOGGER.info("Loaded AutoLang configuration: " + file);
        } catch (Exception error) {
            recordError(error);
        }
    }

    /** Re-reads only when the contents or file state change. Called once per second. */
    public synchronized void reloadIfChanged() {
        try {
            if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                if (!"missing".equals(loadState) || lastAttemptedFingerprint != null) {
                    resetToDefaults();
                }
                return;
            }
            if (Files.isSymbolicLink(file)) {
                lastAttemptedFingerprint = null;
                recordErrorIfChanged("配置文件不能是符号链接");
                return;
            }
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                lastAttemptedFingerprint = null;
                recordErrorIfChanged("配置路径不是普通文件");
                return;
            }

            long size = Files.size(file);
            if (size > MAX_CONFIG_BYTES) {
                byte[] marker = oversizedFingerprint(size, Files.getLastModifiedTime(file));
                if (!sameFingerprint(marker, lastAttemptedFingerprint)) load();
                return;
            }

            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length > MAX_CONFIG_BYTES) {
                byte[] marker = oversizedFingerprint(
                        bytes.length, Files.getLastModifiedTime(file));
                if (!sameFingerprint(marker, lastAttemptedFingerprint)) load();
                return;
            }

            byte[] fingerprint = fingerprint(bytes);
            if (!sameFingerprint(fingerprint, lastAttemptedFingerprint)) load();
        } catch (Exception error) {
            recordErrorIfChanged(error.getClass().getSimpleName() + ": " + safeMessage(error));
        }
    }

    private void resetToDefaults() {
        current = Settings.defaults();
        lastAttemptedFingerprint = null;
        loadState = "missing";
        lastLoadError = "";
    }

    private void recordError(Exception error) {
        recordErrorIfChanged(error.getClass().getSimpleName() + ": " + safeMessage(error));
    }

    private void recordErrorIfChanged(String message) {
        boolean changed = !"error".equals(loadState) || !message.equals(lastLoadError);
        loadState = "error";
        lastLoadError = message;
        if (changed) LOGGER.warning("Could not load AutoLang configuration: " + message);
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        message = message.replace('\n', ' ').replace('\r', ' ').trim();
        return message.length() > 180 ? message.substring(0, 180) : message;
    }

    private static boolean readBoolean(
            Map<String, Object> values, String name, boolean fallback) throws IOException {
        if (!values.containsKey(name)) return fallback;
        Object value = values.get(name);
        if (!(value instanceof Boolean)) throw new IOException(name + " 必须是 true 或 false");
        return ((Boolean) value).booleanValue();
    }

    private static int readInt(
            Map<String, Object> values, String name, int fallback, int minimum, int maximum)
            throws IOException {
        if (!values.containsKey(name)) return fallback;
        Object value = values.get(name);
        if (!(value instanceof Number)) throw new IOException(name + " 必须是整数");
        double number = ((Number) value).doubleValue();
        if (!Double.isFinite(number) || number != Math.rint(number)
                || number < minimum || number > maximum) {
            throw new IOException(name + " 必须是 " + minimum + " 到 " + maximum + " 之间的整数");
        }
        return (int) number;
    }

    private static String readString(
            Map<String, Object> values, String name, String fallback, int maximum)
            throws IOException {
        if (!values.containsKey(name)) return fallback;
        Object value = values.get(name);
        if (!(value instanceof String)) throw new IOException(name + " 必须是字符串");
        String text = ((String) value).trim();
        if (text.length() > maximum) throw new IOException(name + " 超过长度限制");
        return text;
    }

    private static boolean containsHeaderControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7f) return true;
        }
        return false;
    }

    private static byte[] oversizedFingerprint(long size, FileTime modified) {
        return fingerprint(("oversized:" + size + ":" + modified.toMillis())
                .getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] fingerprint(byte[] bytes) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(bytes);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static boolean sameFingerprint(byte[] left, byte[] right) {
        return left != null && right != null && MessageDigest.isEqual(left, right);
    }

    /** Immutable set of settings published through one volatile reference. */
    public static final class Settings {
        public final boolean translatePlayerMessages;
        public final boolean translateServerMessages;
        public final String apiKey;
        public final String apiUrl;
        public final String model;
        public final String protocol;
        public final String targetLanguage;
        public final int hudX;
        public final int hudY;

        private Settings(boolean players, boolean server, String key, String url,
                         String model, String protocol, String language, int hudX, int hudY) {
            this.translatePlayerMessages = players;
            this.translateServerMessages = server;
            this.apiKey = key;
            this.apiUrl = url;
            this.model = model;
            this.protocol = protocol;
            this.targetLanguage = language;
            this.hudX = hudX;
            this.hudY = hudY;
        }

        private static Settings defaults() {
            return new Settings(true, false, "", "", "", "openai", DEFAULT_LANGUAGE, 8, 8);
        }
    }
}
