package com.aaayq.autolang;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.util.Formatting;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Small bounded translator using only Java networking and Minecraft's bundled Gson. */
final class Translator {
    private static final int MAX_INPUT_CHARS = 500;
    private static final int MAX_OUTPUT_TOKENS = 120;
    private static final int CACHE_SIZE = 256;

    private final AutoLangConfig config;
    private final ThreadPoolExecutor worker;
    private final LinkedHashMap<String, String> cache =
            new LinkedHashMap<String, String>(CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > CACHE_SIZE;
                }
            };
    private final Map<String, Set<String>> pending = new HashMap<String, Set<String>>();

    private volatile boolean missingKeyNotified;
    private volatile long lastErrorNotice;

    Translator(AutoLangConfig config) {
        this.config = config;
        worker = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(24),
                runnable -> {
                    Thread thread = new Thread(runnable, "AutoLang-HTTP");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    void translate(String input, String sender) {
        if (!config.enabled || input == null) {
            return;
        }

        final String apiKey = safe(config.apiKey);
        if (apiKey.isEmpty()) {
            if (!missingKeyNotified) {
                missingKeyNotified = true;
                AutoLangClient.showStatus("API Key 未设置。按 K 打开设置。", Formatting.RED);
            }
            return;
        }
        missingKeyNotified = false;

        final String message = input.trim();
        if (message.length() < 2 || message.length() > MAX_INPUT_CHARS
                || message.startsWith("/") || !hasLetters(message)
                || isAlreadyTargetLanguage(message)) {
            return;
        }

        final String target = safe(config.targetLanguage).isEmpty()
                ? "Chinese (Simplified)" : config.targetLanguage.trim();
        final String model = safe(config.model).isEmpty() ? "gpt-4o-mini" : config.model.trim();
        final String endpoint = safe(config.apiUrl).isEmpty()
                ? "https://api.openai.com/v1/chat/completions" : config.apiUrl.trim();
        final String key = endpoint + '\n' + model + '\n' + target + '\n' + message;
        final String displayName = sender == null || sender.trim().isEmpty() ? "Server" : sender;

        synchronized (cache) {
            String cached = cache.get(key);
            if (cached != null) {
                AutoLangClient.showTranslation(displayName, cached);
                return;
            }
        }

        synchronized (pending) {
            Set<String> names = pending.get(key);
            if (names != null) {
                names.add(displayName);
                return;
            }
            names = new LinkedHashSet<String>();
            names.add(displayName);
            pending.put(key, names);
        }

        try {
            worker.execute(() -> {
                try {
                    String result = request(endpoint, apiKey, model, target, message);
                    if (result != null && !result.trim().isEmpty()) {
                        String clean = result.trim();
                        synchronized (cache) {
                            cache.put(key, clean);
                        }

                        Set<String> names;
                        synchronized (pending) {
                            names = pending.remove(key);
                        }
                        if (names != null) {
                            for (String name : names) {
                                AutoLangClient.showTranslation(name, clean);
                            }
                        }
                        return;
                    }
                    throw new IOException("API returned an empty translation");
                } catch (Exception error) {
                    synchronized (pending) {
                        pending.remove(key);
                    }
                    notifyError(error);
                }
            });
        } catch (RejectedExecutionException full) {
            synchronized (pending) {
                pending.remove(key);
            }
            notifyError(new IOException("请求队列已满，请稍后再试"));
        }
    }

    private void notifyError(Exception error) {
        long now = System.currentTimeMillis();
        if (now - lastErrorNotice < 15000L) {
            return;
        }
        lastErrorNotice = now;

        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = error.getClass().getSimpleName();
        }
        if (message.length() > 180) {
            message = message.substring(0, 180);
        }
        AutoLangClient.LOGGER.warn("Translation failed: {}", message);
        AutoLangClient.showStatus("翻译失败：" + message, Formatting.RED);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasLetters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private boolean isAlreadyTargetLanguage(String value) {
        String target = safe(config.targetLanguage).toLowerCase();
        if (!target.contains("chinese") && !target.contains("中文") && !target.startsWith("zh")) {
            return false;
        }

        int letters = 0;
        int han = 0;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isLetter(ch)) {
                letters++;
            }
            if (ch >= '\u4E00' && ch <= '\u9FFF') {
                han++;
            }
        }
        return han >= 4 && han * 3 >= letters * 2;
    }

    private static String request(String endpoint, String apiKey, String model,
                                  String target, String message) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setDoOutput(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");

        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", 0);
        body.addProperty("max_tokens", MAX_OUTPUT_TOKENS);
        body.addProperty("stream", false);

        JsonArray messages = new JsonArray();
        JsonObject system = new JsonObject();
        system.addProperty("role", "system");
        system.addProperty("content",
                "Translate into " + target + ". Output only the translation. Preserve names, URLs and game terms.");
        messages.add(system);

        JsonObject user = new JsonObject();
        user.addProperty("role", "user");
        user.addProperty("content", message);
        messages.add(user);
        body.add("messages", messages);

        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);

        try {
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String response = readBody(stream);

            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status + ": " + extractApiError(response));
            }

            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            if (choices == null || choices.size() == 0) {
                throw new IOException("API response has no choices");
            }

            JsonObject choice = choices.get(0).getAsJsonObject();
            JsonObject resultMessage = choice.getAsJsonObject("message");
            if (resultMessage == null || !resultMessage.has("content")) {
                throw new IOException("API response has no message content");
            }
            JsonElement content = resultMessage.get("content");
            return content == null || content.isJsonNull() ? "" : content.getAsString();
        } finally {
            connection.disconnect();
        }
    }

    private static String readBody(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                text.append(line);
                if (text.length() > 16000) {
                    throw new IOException("API response too large");
                }
            }
            return text.toString();
        }
    }

    private static String extractApiError(String response) {
        try {
            JsonObject root = JsonParser.parseString(response).getAsJsonObject();
            JsonObject error = root.getAsJsonObject("error");
            if (error != null && error.has("message")) {
                return error.get("message").getAsString();
            }
        } catch (Exception ignored) {
            // Return a short generic reason for non-JSON proxy/server errors.
        }
        return response == null || response.isEmpty() ? "empty error response" : response;
    }
}
