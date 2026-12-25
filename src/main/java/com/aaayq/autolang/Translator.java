package com.aaayq.autolang;

import net.minecraft.util.Formatting;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Small, rate-limited HTTPS translation client using Java SE only. */
final class Translator {
    private static final int MAX_INPUT_CHARS = 1000;
    private static final int MAX_OUTPUT_CHARS = 1200;
    private static final int MAX_OUTPUT_TOKENS = 384;
    private static final int MAX_RESPONSE_CHARS = 24000;
    private static final int CACHE_SIZE = 128;
    private static final int QUEUE_SIZE = 16;
    private static final int MAX_PENDING = QUEUE_SIZE + 1;
    private static final int MAX_PENDING_SENDERS = 8;
    private static final int MAX_REQUESTS_PER_MINUTE = 8;
    private static final long MIN_REQUEST_INTERVAL_NANOS =
            TimeUnit.SECONDS.toNanos(3);
    private static final long REQUEST_WINDOW_NANOS =
            TimeUnit.MINUTES.toNanos(1);

    private final AutoLangConfig config;
    private final ThreadPoolExecutor worker;
    private final LinkedHashMap<String, String> cache =
            new LinkedHashMap<String, String>(CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, String> eldest) {
                    return size() > CACHE_SIZE;
                }
            };
    private final Map<String, Set<String>> pending =
            new HashMap<String, Set<String>>();
    private final Deque<Long> requestTimes = new ArrayDeque<Long>();

    private volatile boolean missingKeyNotified;
    private volatile long lastErrorNotice;
    private long lastRequestNanos;

    Translator(AutoLangConfig config) {
        this.config = config;
        worker = new ThreadPoolExecutor(
                1,
                1,
                0L,
                TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<Runnable>(QUEUE_SIZE),
                runnable -> {
                    Thread thread = new Thread(runnable, "AutoLang-HTTP");
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    void translate(String input, String sender) {
        if (input == null) {
            return;
        }

        String apiKey = safe(config.apiKey);
        if (apiKey.isEmpty()) {
            notifyMissingKey();
            return;
        }
        missingKeyNotified = false;

        String message = input.trim();
        if (message.length() < 2
                || message.length() > MAX_INPUT_CHARS
                || message.startsWith("/")
                || !hasLetters(message)
                || isAlreadyTargetLanguage(message)) {
            return;
        }

        String endpoint = safe(config.apiUrl);
        String model = safe(config.model);
        String target = safe(config.targetLanguage);
        if (endpoint.isEmpty()) {
            endpoint = "https://api.openai.com/v1/chat/completions";
        }
        if (model.isEmpty()) {
            model = "gpt-4o-mini";
        }
        if (target.isEmpty()) {
            target = "Chinese (Simplified)";
        }

        if (apiKey.length() > 512 || hasHeaderControl(apiKey)
                || endpoint.length() > 512 || model.length() > 128
                || target.length() > 64) {
            notifyError(new IOException("API 设置超出长度或格式限制"));
            return;
        }

        final String requestEndpoint = endpoint;
        final String requestModel = model;
        final String requestTarget = target;
        final String requestKey = requestEndpoint + '\n'
                + requestModel + '\n' + requestTarget + '\n' + message;
        final String displayName =
                sender == null || sender.trim().isEmpty()
                        ? "Player" : sender.trim();

        synchronized (cache) {
            String cached = cache.get(requestKey);
            if (cached != null) {
                AutoLangClient.showTranslation(displayName, cached);
                return;
            }
        }

        synchronized (pending) {
            Set<String> names = pending.get(requestKey);
            if (names != null) {
                if (names.size() < MAX_PENDING_SENDERS) {
                    names.add(displayName);
                }
                return;
            }

            if (pending.size() >= MAX_PENDING) {
                notifyError(new IOException("翻译请求达到安全限额；请稍后再发送消息"));
                return;
            }

            names = new LinkedHashSet<String>();
            names.add(displayName);
            pending.put(requestKey, names);
        }

        try {
            worker.execute(() -> {
                try {
                    awaitRequestSlot();
                    String result = request(
                            requestEndpoint, apiKey, requestModel,
                            requestTarget, message);
                    String clean = result == null ? "" : result.trim();
                    if (clean.isEmpty()) {
                        throw new IOException("API 返回了空翻译");
                    }
                    if (clean.length() > MAX_OUTPUT_CHARS) {
                        clean = clean.substring(0, MAX_OUTPUT_CHARS);
                    }

                    synchronized (cache) {
                        cache.put(requestKey, clean);
                    }

                    Set<String> names;
                    synchronized (pending) {
                        names = pending.remove(requestKey);
                    }
                    if (names != null) {
                        for (String name : names) {
                            AutoLangClient.showTranslation(name, clean);
                        }
                    }
                } catch (Exception error) {
                    synchronized (pending) {
                        pending.remove(requestKey);
                    }
                    notifyError(error);
                }
            });
        } catch (RejectedExecutionException full) {
            synchronized (pending) {
                pending.remove(requestKey);
            }
        }
    }

    /**
     * Pace requests on the worker thread instead of dropping normal chat bursts.
     * The queue remains bounded, and the same global limits still apply.
     */
    private void awaitRequestSlot() throws IOException {
        while (true) {
            long waitNanos;
            long now = System.nanoTime();

            while (!requestTimes.isEmpty()
                    && now - requestTimes.peekFirst() >= REQUEST_WINDOW_NANOS) {
                requestTimes.removeFirst();
            }

            long intervalWait = lastRequestNanos == 0L
                    ? 0L
                    : MIN_REQUEST_INTERVAL_NANOS - (now - lastRequestNanos);
            long windowWait = requestTimes.size() >= MAX_REQUESTS_PER_MINUTE
                    ? REQUEST_WINDOW_NANOS - (now - requestTimes.peekFirst())
                    : 0L;

            waitNanos = Math.max(intervalWait, windowWait);
            if (waitNanos <= 0L) {
                requestTimes.addLast(now);
                lastRequestNanos = now;
                return;
            }

            try {
                TimeUnit.NANOSECONDS.sleep(waitNanos);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("翻译请求已中断", interrupted);
            }
        }
    }

    private void notifyMissingKey() {
        if (!missingKeyNotified) {
            missingKeyNotified = true;
            AutoLangClient.showStatus(
                    "尚未设置 API Key。按 K 打开设置。",
                    Formatting.RED);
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
        if (message.length() > 160) {
            message = message.substring(0, 160);
        }
        AutoLangClient.LOGGER.warning("Translation failed: " + message);
        AutoLangClient.showStatus(
                "翻译失败：" + message, Formatting.RED);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static boolean hasHeaderControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < 0x20 || ch == 0x7f) {
                return true;
            }
        }
        return false;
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
        String target = safe(config.targetLanguage).toLowerCase(Locale.ROOT);
        if (!target.contains("chinese")
                && !target.contains("中文")
                && !target.startsWith("zh")) {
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
        return han >= 8 && han >= letters * 2;
    }

    private static String request(
            String endpoint, String apiKey, String model,
            String target, String message) throws Exception {
        URL url = new URL(endpoint);
        int port = url.getPort();
        if (!"https".equalsIgnoreCase(url.getProtocol())
                || url.getHost().isEmpty()
                || url.getUserInfo() != null
                || url.getRef() != null
                || port == 0
                || port > 65535) {
            throw new IOException(
                    "API 地址必须是有效 HTTPS 地址，且不能包含账号、密码或片段");
        }

        HttpURLConnection connection =
                (HttpURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setAllowUserInteraction(false);
        connection.setRequestMethod("POST");
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        connection.setDoOutput(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-store");
        connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        connection.setRequestProperty(
                "Content-Type", "application/json; charset=utf-8");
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

        byte[] bytes = MiniJson.stringify(body)
                .getBytes(StandardCharsets.UTF_8);

        try {
            connection.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(bytes);
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String response = readBody(stream);

            if (status < 200 || status >= 300) {
                String detail = response.replaceAll("\\s+", " ").trim();
                if (detail.length() > 120) {
                    detail = detail.substring(0, 120);
                }
                throw new IOException(httpError(status)
                        + (detail.isEmpty() ? "" : "：" + detail));
            }

            Map<String, Object> root =
                    MiniJson.object(MiniJson.parse(response));
            Object choicesValue = root.get("choices");
            if (!(choicesValue instanceof List)
                    || ((List<?>) choicesValue).isEmpty()) {
                throw new IOException("API 响应中没有 choices");
            }

            Map<String, Object> choice = MiniJson.object(
                    ((List<?>) choicesValue).get(0));
            Map<String, Object> resultMessage =
                    MiniJson.object(choice.get("message"));
            String content = MiniJson.string(
                    resultMessage.get("content"), "");
            if (content.isEmpty()) {
                throw new IOException("API 响应中没有翻译内容");
            }
            return content;
        } finally {
            connection.disconnect();
        }
    }

    private static String httpError(int status) {
        switch (status) {
            case 401:
                return "HTTP 401：API Key 无效或未获授权";
            case 403:
                return "HTTP 403：API 权限不足";
            case 404:
                return "HTTP 404：API 地址或模型不存在";
            case 429:
                return "HTTP 429：API 限流或额度不足";
            default:
                return "API 请求失败，HTTP " + status;
        }
    }

    private static String readBody(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }

        try (InputStreamReader reader =
                     new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            StringBuilder text = new StringBuilder();
            char[] buffer = new char[1024];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                if (text.length() + count > MAX_RESPONSE_CHARS) {
                    throw new IOException("API 响应超过 24 KB 限制");
                }
                text.append(buffer, 0, count);
            }
            return text.toString();
        }
    }
}
