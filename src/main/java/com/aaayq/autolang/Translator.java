package com.aaayq.autolang;

import net.minecraft.util.Formatting;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Bounded, rate-limited HTTPS translation client using Java SE only. */
final class Translator {
    private static final int MAX_INPUT_CHARS = 1000;
    private static final int MAX_OUTPUT_CHARS = 1200;
    private static final int MAX_OUTPUT_TOKENS = 384;
    private static final int MAX_RESPONSE_CHARS = 24000;
    private static final int CACHE_SIZE = 128;
    private static final int QUEUE_SIZE = 16;
    private static final int MAX_PENDING_REQUESTS = QUEUE_SIZE + 1;
    private static final int MAX_PENDING_MESSAGES = 16;
    private static final int MAX_PENDING_SENDERS = 8;
    private static final int MAX_REQUESTS_PER_MINUTE = 8;
    private static final long MIN_REQUEST_INTERVAL_NANOS =
            TimeUnit.SECONDS.toNanos(3);
    private static final long REQUEST_WINDOW_NANOS =
            TimeUnit.MINUTES.toNanos(1);
    private static final long ERROR_NOTICE_INTERVAL_MILLIS = 15000L;

    private final AutoLangConfig config;
    private final ThreadPoolExecutor worker;
    private final Object stateLock = new Object();
    private final LinkedHashMap<String, String> cache =
            new LinkedHashMap<String, String>(CACHE_SIZE, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, String> eldest) {
                    return size() > CACHE_SIZE;
                }
            };
    private final Map<String, PendingRecipients> pending =
            new HashMap<String, PendingRecipients>();
    private final Deque<Long> requestTimes = new ArrayDeque<Long>();

    private boolean missingKeyNotified;
    private boolean hasErrorNotice;
    private long lastErrorNoticeMillis;
    private boolean hasSentRequest;
    private long lastRequestNanos;
    private volatile boolean closed;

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
        if (closed || input == null) {
            return;
        }

        String message = input.trim();
        String target = defaulted(config.targetLanguage, "Chinese (Simplified)");
        if (message.length() < 2
                || message.length() > MAX_INPUT_CHARS
                || message.startsWith("/")
                || !hasLetters(message)
                || isAlreadyTargetLanguage(message, target)) {
            return;
        }

        String apiKey = safe(config.apiKey);
        if (apiKey.isEmpty()) {
            notifyMissingKey();
            return;
        }
        clearMissingKeyNotice();

        String endpoint = safe(config.apiUrl);
        String model = safe(config.model);
        String protocol = defaulted(config.protocol, "openai").toLowerCase(Locale.ROOT);

        if (!"openai".equals(protocol) && !"anthropic".equals(protocol)) {
            notifyError(new IOException("不支持的协议：" + protocol));
            return;
        }
        if (model.isEmpty()) {
            notifyError(new IOException("尚未填写模型名称。请在 autolang.json 中填写 model。"));
            return;
        }
        if (endpoint.isEmpty()) {
            notifyError(new IOException("尚未填写 API 地址。按 K 打开设置。"));
            return;
        }

        if (apiKey.length() > 512 || hasHeaderControl(apiKey)
                || endpoint.length() > 512
                || model.length() > 128 || target.length() > 64) {
            notifyError(new IOException("API 设置超出长度或格式限制"));
            return;
        }

        String requestKey = makeRequestKey(
                apiKey, endpoint, model + "|" + protocol, target, message);
        String displayName = sender == null || sender.trim().isEmpty()
                ? "Player" : sender.trim();

        String cachedTranslation;
        boolean shouldSubmit = false;
        String queueError = null;

        synchronized (stateLock) {
            cachedTranslation = cache.get(requestKey);
            if (cachedTranslation == null) {
                PendingRecipients recipients = pending.get(requestKey);
                if (recipients != null) {
                    if (!recipients.add(displayName)) {
                        queueError = "同一消息的待翻译数量已达到限制";
                    }
                } else if (pending.size() >= MAX_PENDING_REQUESTS) {
                    queueError = "翻译队列已满，本条消息未加入队列";
                } else {
                    recipients = new PendingRecipients();
                    recipients.add(displayName);
                    pending.put(requestKey, recipients);
                    shouldSubmit = true;
                }
            }
        }

        if (cachedTranslation != null) {
            AutoLangClient.showTranslation(displayName, cachedTranslation);
            return;
        }
        if (queueError != null) {
            notifyError(new IOException(queueError));
            return;
        }
        if (!shouldSubmit) {
            return;
        }

        try {
            worker.execute(() -> runTranslation(
                    requestKey,
                    endpoint,
                    apiKey,
                    model,
                    protocol,
                    target,
                    message));
        } catch (RejectedExecutionException full) {
            synchronized (stateLock) {
                pending.remove(requestKey);
            }
            if (!closed) {
                notifyError(new IOException(
                        "翻译队列已满，本条消息未加入队列", full));
            }
        }
    }

    private void runTranslation(
            String requestKey,
            String endpoint,
            String apiKey,
            String model,
            String protocol,
            String target,
            String message) {
        try {
            awaitRequestSlot();
            if (closed) {
                return;
            }

            String result = request(
                    endpoint, apiKey, model, protocol, target, message);
            String translated = result == null ? "" : result.trim();
            if (translated.isEmpty()) {
                throw new IOException("API 返回了空翻译");
            }
            if (translated.length() > MAX_OUTPUT_CHARS) {
                int end = MAX_OUTPUT_CHARS;
                if (Character.isHighSurrogate(translated.charAt(end - 1))
                        && end < translated.length()
                        && Character.isLowSurrogate(translated.charAt(end))) {
                    end--;
                }
                translated = translated.substring(0, end);
            }

            List<String> recipients;
            synchronized (stateLock) {
                PendingRecipients pendingRecipients = pending.remove(requestKey);
                if (closed) {
                    return;
                }
                cache.put(requestKey, translated);
                recipients = pendingRecipients == null
                        ? new ArrayList<String>()
                        : pendingRecipients.toList();
            }

            for (String recipient : recipients) {
                AutoLangClient.showTranslation(recipient, translated);
            }
        } catch (Exception error) {
            synchronized (stateLock) {
                pending.remove(requestKey);
            }
            if (!closed) {
                notifyError(error);
            }
        }
    }

    /**
     * Pace requests on the worker thread. A single worker owns this limiter,
     * so timestamps need no additional locking.
     */
    private void awaitRequestSlot() throws IOException {
        while (true) {
            if (closed) {
                throw new IOException("翻译客户端已关闭");
            }

            long now = System.nanoTime();
            while (!requestTimes.isEmpty()
                    && now - requestTimes.peekFirst() >= REQUEST_WINDOW_NANOS) {
                requestTimes.removeFirst();
            }

            long intervalWait = hasSentRequest
                    ? MIN_REQUEST_INTERVAL_NANOS - (now - lastRequestNanos)
                    : 0L;
            long windowWait = requestTimes.size() >= MAX_REQUESTS_PER_MINUTE
                    ? REQUEST_WINDOW_NANOS - (now - requestTimes.peekFirst())
                    : 0L;
            long waitNanos = Math.max(intervalWait, windowWait);

            if (waitNanos <= 0L) {
                requestTimes.addLast(now);
                lastRequestNanos = now;
                hasSentRequest = true;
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

    void close() {
        closed = true;
        worker.shutdownNow();
        synchronized (stateLock) {
            pending.clear();
        }
    }

    private synchronized void notifyMissingKey() {
        if (!missingKeyNotified && !closed) {
            missingKeyNotified = true;
            AutoLangClient.showStatus(
                    "尚未设置 API Key。按 K 打开设置。",
                    Formatting.RED);
        }
    }

    private synchronized void clearMissingKeyNotice() {
        missingKeyNotified = false;
    }

    private synchronized void notifyError(Exception error) {
        long now = System.currentTimeMillis();
        if (hasErrorNotice
                && now - lastErrorNoticeMillis < ERROR_NOTICE_INTERVAL_MILLIS) {
            return;
        }
        hasErrorNotice = true;
        lastErrorNoticeMillis = now;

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

    private static String makeRequestKey(
            String apiKey,
            String endpoint,
            String model,
            String target,
            String message) {
        StringBuilder key = new StringBuilder();
        key.append(fingerprint(apiKey));
        appendKeyPart(key, endpoint);
        appendKeyPart(key, model);
        appendKeyPart(key, target);
        appendKeyPart(key, message);
        return key.toString();
    }

    private static void appendKeyPart(StringBuilder key, String value) {
        key.append(value.length()).append(':').append(value);
    }

    private static String fingerprint(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte item : digest) {
                result.append(Character.forDigit((item >>> 4) & 0x0f, 16));
                result.append(Character.forDigit(item & 0x0f, 16));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String defaulted(String value, String fallback) {
        String text = safe(value);
        return text.isEmpty() ? fallback : text;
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

    static boolean isAlreadyTargetLanguage(String value, String target) {
        String language = target.toLowerCase(Locale.ROOT);
        if (!language.contains("chinese")
                && !language.contains("中文")
                && !language.startsWith("zh")) {
            return false;
        }

        int han = 0;
        int otherLetters = 0;
        for (int offset = 0; offset < value.length();) {
            int codePoint = value.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (!Character.isLetter(codePoint)) {
                continue;
            }
            if (Character.UnicodeScript.of(codePoint)
                    == Character.UnicodeScript.HAN) {
                han++;
            } else {
                otherLetters++;
            }
        }
        return han >= 8 && han >= otherLetters * 2;
    }

    private static String request(
            String endpoint,
            String apiKey,
            String model,
            String protocol,
            String target,
            String message) throws Exception {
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
        if ("anthropic".equals(protocol)) {
            connection.setRequestProperty("x-api-key", apiKey);
            connection.setRequestProperty("anthropic-version", "2023-06-01");
        } else {
            connection.setRequestProperty("Authorization", "Bearer " + apiKey);
        }
        connection.setRequestProperty(
                "Content-Type", "application/json; charset=utf-8");
        connection.setRequestProperty("Accept", "application/json");

        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("model", model);
        body.put("max_tokens", Integer.valueOf(MAX_OUTPUT_TOKENS));
        String systemPrompt = "Translate into " + target
                + ". Output only the translation. Preserve names, URLs and game terms.";
        if ("anthropic".equals(protocol)) {
            body.put("temperature", Integer.valueOf(0));
            body.put("system", systemPrompt);
            List<Object> messages = new ArrayList<Object>(1);
            Map<String, Object> user = new LinkedHashMap<String, Object>();
            user.put("role", "user");
            user.put("content", message);
            messages.add(user);
            body.put("messages", messages);
        } else {
            body.put("temperature", Integer.valueOf(0));
            body.put("stream", Boolean.FALSE);
            List<Object> messages = new ArrayList<Object>(2);
            Map<String, Object> system = new LinkedHashMap<String, Object>();
            system.put("role", "system");
            system.put("content", systemPrompt);
            messages.add(system);
            Map<String, Object> user = new LinkedHashMap<String, Object>();
            user.put("role", "user");
            user.put("content", message);
            messages.add(user);
            body.put("messages", messages);
        }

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
                if (!apiKey.isEmpty()) {
                    detail = detail.replace(apiKey, "[redacted]");
                }
                if (detail.length() > 120) {
                    detail = detail.substring(0, 120);
                }
                throw new IOException(httpError(status)
                        + (detail.isEmpty() ? "" : "：" + detail));
            }

            Map<String, Object> root = MiniJson.object(MiniJson.parse(response));
            String content;
            if ("anthropic".equals(protocol)) {
                Object blocksValue = root.get("content");
                if (!(blocksValue instanceof List) || ((List<?>) blocksValue).isEmpty()) {
                    throw new IOException("Anthropic 响应中没有 content");
                }
                StringBuilder combined = new StringBuilder();
                for (Object item : (List<?>) blocksValue) {
                    Map<String, Object> block = MiniJson.object(item);
                    if ("text".equals(MiniJson.string(block.get("type"), ""))) {
                        combined.append(MiniJson.string(block.get("text"), ""));
                    }
                }
                content = combined.toString();
            } else {
                Object choicesValue = root.get("choices");
                if (!(choicesValue instanceof List) || ((List<?>) choicesValue).isEmpty()) {
                    throw new IOException("API 响应中没有 choices");
                }
                Map<String, Object> choice = MiniJson.object(((List<?>) choicesValue).get(0));
                Map<String, Object> resultMessage = MiniJson.object(choice.get("message"));
                content = MiniJson.string(resultMessage.get("content"), "");
            }
            if (content.isEmpty()) throw new IOException("API 响应中没有翻译内容");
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

    /** Preserves repeated identical messages while sharing one API request. */
    private static final class PendingRecipients {
        private final LinkedHashMap<String, Integer> counts =
                new LinkedHashMap<String, Integer>();
        private int total;

        boolean add(String sender) {
            Integer current = counts.get(sender);
            if (total >= MAX_PENDING_MESSAGES
                    || (current == null && counts.size() >= MAX_PENDING_SENDERS)) {
                return false;
            }
            counts.put(sender, Integer.valueOf(
                    current == null ? 1 : current.intValue() + 1));
            total++;
            return true;
        }

        List<String> toList() {
            List<String> result = new ArrayList<String>(total);
            for (Map.Entry<String, Integer> entry : counts.entrySet()) {
                for (int i = 0; i < entry.getValue().intValue(); i++) {
                    result.add(entry.getKey());
                }
            }
            return result;
        }
    }
}
