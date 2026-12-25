package com.aaayq.autolang;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Small, bounded, single-worker translation client. No HTTP library is required. */
final class Translator {
    private static final int MAX_INPUT_CHARS = 500;
    private static final int MAX_OUTPUT_TOKENS = 120;
    private static final int CACHE_SIZE = 256;

    private final AutoLangConfig config;
    private final ThreadPoolExecutor worker;
    private final LinkedHashMap<String, String> cache =
            new LinkedHashMap<String, String>(CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, String> eldest) {
                    return size() > CACHE_SIZE;
                }
            };
    private final Set<String> pending = new HashSet<String>();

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
        if (input == null) {
            return;
        }

        String message = input.trim();
        if (message.length() < 2 || message.length() > MAX_INPUT_CHARS) {
            return;
        }
        if (message.startsWith("/") || !hasLetters(message) || isAlreadyTargetLanguage(message)) {
            return;
        }

        final String target = config.targetLanguage.trim();
        final String key = target + '\n' + message;

        synchronized (cache) {
            String cached = cache.get(key);
            if (cached != null) {
                AutoLangClient.showTranslation(sender, cached);
                return;
            }
        }

        synchronized (pending) {
            if (!pending.add(key)) {
                return;
            }
        }

        final String apiKey = config.apiKey;
        final String apiUrl = config.apiUrl;
        final String model = config.model;

        try {
            worker.execute(() -> {
                try {
                    String result = request(apiUrl, apiKey, model, target, message);
                    if (result != null && !result.trim().isEmpty()) {
                        String clean = result.trim();
                        synchronized (cache) {
                            cache.put(key, clean);
                        }
                        AutoLangClient.showTranslation(sender, clean);
                    }
                } catch (Exception error) {
                    AutoLangClient.LOGGER.warn("Translation request failed: {}", error.getClass().getSimpleName());
                } finally {
                    synchronized (pending) {
                        pending.remove(key);
                    }
                }
            });
        } catch (RejectedExecutionException full) {
            synchronized (pending) {
                pending.remove(key);
            }
        }
    }

    private static boolean hasLetters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isLetter(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    // Avoid paying for messages already written in the default target language.
    private boolean isAlreadyTargetLanguage(String value) {
        String target = config.targetLanguage.toLowerCase();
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
        return han >= 2 && han * 2 >= letters;
    }

    private static String request(String endpoint, String apiKey, String model,
                                  String target, String message) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setDoOutput(true);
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
        system.addProperty("content", "Translate into " + target + ". Return only the translation. Preserve names, URLs and game terms.");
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

            if (status < 200 || status >= 300) {
                if (stream != null) {
                    stream.close();
                }
                throw new java.io.IOException("HTTP " + status);
            }

            String response;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                StringBuilder text = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    text.append(line);
                }
                response = text.toString();
            }

            return JsonParser.parseString(response)
                    .getAsJsonObject()
                    .getAsJsonArray("choices")
                    .get(0).getAsJsonObject()
                    .getAsJsonObject("message")
                    .get("content").getAsString();
        } finally {
            connection.disconnect();
        }
    }
}
