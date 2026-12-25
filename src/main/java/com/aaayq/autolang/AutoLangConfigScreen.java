package com.aaayq.autolang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Read-only configuration status screen. Edit autolang.json outside the game. */
public final class AutoLangConfigScreen extends Screen {
    private final Screen parent;
    private String testStatus = "";

    public AutoLangConfigScreen(Screen parent) {
        super(Text.literal("AutoLang - 配置状态"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("测试 API"), button -> {
            testStatus = "测试请求已加入队列……";
            AutoLangClient.testApi(result -> {
                if (client != null) client.execute(() -> testStatus = result);
            });
        }).dimensions(width / 2 - 105, height - 35, 100, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("关闭"), button -> {
            if (client != null) client.setScreen(parent);
        }).dimensions(width / 2 + 5, height - 35, 100, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        super.render(context, mouseX, mouseY, delta);

        AutoLangConfig config = AutoLangClient.CONFIG;
        AutoLangConfig.Settings settings = config.snapshot();
        int x = width / 2 - 150;

        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 18, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer,
                "配置文件只读：Mod 不会自动创建、修改或删除 JSON。",
                x, 44, 0x55FF55);

        String state = config.getLoadState();
        if ("loaded".equals(state)) {
            context.drawTextWithShadow(textRenderer, "配置状态：已加载", x, 66, 0x55FF55);
        } else if ("error".equals(state)) {
            context.drawTextWithShadow(textRenderer,
                    "配置状态：读取失败（保留上次有效配置）", x, 66, 0xFF5555);
            context.drawTextWithShadow(textRenderer,
                    shorten(config.getLastLoadError(), 58), x, 84, 0xFF7777);
        } else {
            context.drawTextWithShadow(textRenderer,
                    "配置状态：未找到文件，当前使用内存默认值", x, 66, 0xFFFF55);
        }

        context.drawTextWithShadow(textRenderer, "协议：" + settings.protocol, x, 108, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer,
                "模型：" + (settings.model.isEmpty() ? "(未设置)" : shorten(settings.model, 45)),
                x, 126, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer,
                "玩家消息翻译：" + (settings.translatePlayerMessages ? "开启" : "关闭"),
                x, 144, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer,
                "服务器消息翻译：" + (settings.translateServerMessages ? "开启" : "关闭"),
                x, 162, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer,
                "配置路径：" + shorten(config.getConfigPath().toString(), 48),
                x, 186, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer,
                "API Key 已隐藏。修改 JSON 后约 1 秒自动重载。",
                x, 204, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer,
                "HUD 坐标（左上角）：X=" + settings.hudX + "，Y=" + settings.hudY,
                x, 222, 0xA0A0A0);

        if (!testStatus.isEmpty()) {
            context.drawTextWithShadow(textRenderer,
                    shorten(testStatus, 58), x, 246,
                    testStatus.startsWith("API 请求成功") ? 0x55FF55 : 0xFFFF55);
        }
    }

    private static String shorten(String value, int maximum) {
        if (value == null) return "";
        return value.length() > maximum
                ? value.substring(0, Math.max(0, maximum - 3)) + "..."
                : value;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
