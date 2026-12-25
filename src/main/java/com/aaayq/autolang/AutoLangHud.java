package com.aaayq.autolang;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;

/**
 * Chat-like translation overlay positioned at the upper-left corner.
 *
 * The panel background is 50% opaque, like a compact Minecraft chat feed.
 * Messages are appended in arrival order and fade out after twelve seconds.
 */
final class AutoLangHud {
    static final String SERVER_SOURCE = "\u0000autolang:server";

    private static final int HORIZONTAL_PADDING = 4;
    private static final int VERTICAL_PADDING = 2;
    private static final int LINE_HEIGHT = 9;
    private static final int ROW_HEIGHT = 13;
    private static final int MAX_ENTRIES = 20;
    private static final int MAX_VISIBLE_LINES = 10;
    private static final long VISIBLE_MILLIS = 12_000L;
    private static final long FADE_MILLIS = 2_000L;
    private static final int PANEL_ALPHA = 128; // 50% opacity

    private static final Deque<Entry> ENTRIES = new ArrayDeque<Entry>();

    private AutoLangHud() {
    }

    static void register() {
        HudRenderCallback.EVENT.register(AutoLangHud::render);
    }

    static String formatTranslation(String sender, String translated) {
        String value = translated == null ? "" : translated;
        if (SERVER_SOURCE.equals(sender)) {
            return "服务器：" + value;
        }
        String name = sender == null || sender.trim().isEmpty()
                ? "玩家" : sender.trim();
        return name + "：" + value;
    }

    static void addTranslation(String sender, String translated) {
        String label;
        Formatting labelColor;
        if (SERVER_SOURCE.equals(sender)) {
            label = "服务器：";
            labelColor = Formatting.GOLD;
        } else {
            label = sender == null || sender.trim().isEmpty()
                    ? "玩家：" : sender.trim() + "：";
            labelColor = Formatting.AQUA;
        }

        Text line = Text.literal(label).formatted(labelColor)
                .append(Text.literal(translated == null ? "" : translated)
                        .formatted(Formatting.WHITE));
        enqueue(line);
    }

    static void addStatus(String message, Formatting color) {
        Text line = Text.literal("[AutoLang] ").formatted(color)
                .append(Text.literal(message == null ? "" : message)
                        .formatted(Formatting.WHITE));
        enqueue(line);
    }

    private static void enqueue(Text text) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;

        client.execute(() -> {
            synchronized (ENTRIES) {
                ENTRIES.addLast(new Entry(text, System.currentTimeMillis()));
                while (ENTRIES.size() > MAX_ENTRIES) {
                    ENTRIES.removeFirst();
                }
            }
        });
    }

    private static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.textRenderer == null) return;

        AutoLangConfig.Settings settings = AutoLangClient.CONFIG.snapshot();
        int screenWidth = client.getWindow().getScaledWidth();
        int screenHeight = client.getWindow().getScaledHeight();
        int left = Math.max(0, Math.min(settings.hudX, Math.max(0, screenWidth - 40)));
        int top = Math.max(0, Math.min(settings.hudY, Math.max(0, screenHeight - 24)));
        int availableWidth = Math.max(40, screenWidth - left - 8);
        int textWidth = Math.min(360, availableWidth - HORIZONTAL_PADDING * 2);
        int maximumLines = Math.min(
                MAX_VISIBLE_LINES,
                Math.max(1, (screenHeight - top - 12) / ROW_HEIGHT));

        List<RenderedLine> lines = new ArrayList<RenderedLine>();
        long now = System.currentTimeMillis();

        synchronized (ENTRIES) {
            Iterator<Entry> iterator = ENTRIES.iterator();
            while (iterator.hasNext()) {
                Entry entry = iterator.next();
                long age = now - entry.createdAt;
                if (age >= VISIBLE_MILLIS) {
                    iterator.remove();
                    continue;
                }

                List<OrderedText> wrapped =
                        client.textRenderer.wrapLines(entry.text, textWidth);
                for (OrderedText line : wrapped) {
                    lines.add(new RenderedLine(line, age));
                }
            }
        }

        // Keep the newest lines if the overlay is full, while preserving order.
        while (lines.size() > maximumLines) {
            lines.remove(0);
        }

        TextRenderer renderer = client.textRenderer;
        int y = top;
        for (RenderedLine line : lines) {
            float fade = line.age >= VISIBLE_MILLIS - FADE_MILLIS
                    ? Math.max(0.0f,
                            (VISIBLE_MILLIS - line.age) / (float) FADE_MILLIS)
                    : 1.0f;

            int backgroundAlpha = Math.round(PANEL_ALPHA * fade);
            int background = (backgroundAlpha << 24);
            int textAlpha = Math.round(255.0f * fade);
            int textColor = (textAlpha << 24) | 0x00FFFFFF;

            int width = renderer.getWidth(line.text);
            int boxWidth = Math.min(
                    textWidth + HORIZONTAL_PADDING * 2,
                    width + HORIZONTAL_PADDING * 2);
            context.fill(
                    left, y,
                    left + Math.max(24, boxWidth),
                    y + ROW_HEIGHT,
                    background);

            context.drawTextWithShadow(
                    renderer,
                    line.text,
                    left + HORIZONTAL_PADDING,
                    y + VERTICAL_PADDING,
                    textColor);
            y += ROW_HEIGHT;
        }
    }

    private static final class Entry {
        private final Text text;
        private final long createdAt;

        private Entry(Text text, long createdAt) {
            this.text = text;
            this.createdAt = createdAt;
        }
    }

    private static final class RenderedLine {
        private final OrderedText text;
        private final long age;

        private RenderedLine(OrderedText text, long age) {
            this.text = text;
            this.age = age;
        }
    }
}
