package com.aaayq.autolang;

import net.minecraft.util.Formatting;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded translation client using only Java SE networking and MiniJson. */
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
        AutoLangClient.LOGGER.warning("Translation failed: " + message);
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
            if (Character.isLetter(ch)) letters++;
            if (ch >= '\u4E00' && ch <= '\u9FFF') han++;
        }
        return han >= 4 && han * 3 >= letters * 2;
    }

    private static String request(String endpoint, String apiKey, String model,
                                  String target, String message) throws Exception {
        URL url = new URL(endpoint);
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("API 地址必须使用 HTTPS");
        }
        if (url.getUserInfo() != null) {
            throw new IOException("API 地址不能包含用户名或密码");
        }

        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setDoOutput(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");

        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("model", model);
        body.put("temperature", Integer.valueOf(0));
        body.put("max_tokens", Integer.valueOf(MAX_OUTPUT_TOKENS));
        body.put("stream", Boolean.FALSE);

        List<Object> messages = new ArrayList<Object>(2);
        Map<String, Object> system = new LinkedHashMap<String, Object>();
        system.put("role", "system");
        system.put("content", "Translate into " + target
                + ". Output only the translation. Preserve names, URLs and game terms.");
        messages.add(system);

        Map<String, Object> user = new LinkedHashMap<String, Object>();
        user.put("role", "user");
        user.put("content", message);
        messages.add(user);
        body.put("messages", messages);

        byte[] bytes = MiniJson.stringify(body).getBytes(StandardCharsets.UTF_8);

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

            Map<String, Object> root = MiniJson.object(MiniJson.parse(response));
            Object choicesValue = root.get("choices");
            if (!(choicesValue instanceof List) || ((List<?>) choicesValue).isEmpty()) {
                throw new IOException("API response has no choices");
            }

            Map<String, Object> choice = MiniJson.object(((List<?>) choicesValue).get(0));
            Map<String, Object> resultMessage = MiniJson.object(choice.get("message"));
            String content = MiniJson.string(resultMessage.get("content"), "");
            if (content.isEmpty()) {
                throw new IOException("API response has no message content");
            }
            return content;
        } finally {
            connection.disconnect();
        }
    }

    private static String readBody(InputStream stream) throws IOException {
        if (stream == null) return "";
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
            Map<String, Object> root = MiniJson.object(MiniJson.parse(response));
            Object errorValue = root.get("error");
            if (errorValue instanceof Map) {
                Object message = ((Map<?, ?>) errorValue).get("message");
                if (message instanceof String) return (String) message;
            }
        } catch (Exception ignored) {
            // Use a generic HTTP error for non-JSON responses.
        }
        return response == null || response.isEmpty() ? "empty error response" : response;
    }
}
