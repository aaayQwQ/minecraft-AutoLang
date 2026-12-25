package com.aaayq.autolang;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Read-only information screen. Edit autolang.json outside the game. */
public final class AutoLangConfigScreen extends Screen {
    private final Screen parent;

    public AutoLangConfigScreen(Screen parent) {
        super(Text.literal("AutoLang - 配置状态"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("关闭"), button -> {
            if (client != null) client.setScreen(parent);
        }).dimensions(width / 2 - 50, height - 35, 100, 20).build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context);
        super.render(context, mouseX, mouseY, delta);
        AutoLangConfig config = AutoLangClient.CONFIG;
        int x = width / 2 - 150;
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 18, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "配置文件仅由 Mod 读取，不会自动创建或写入。",
                x, 48, 0x55FF55);
        context.drawTextWithShadow(textRenderer, "协议：" + config.protocol, x, 72, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "模型：" + (config.model.isEmpty() ? "(未设置)" : config.model),
                x, 90, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "玩家消息翻译：" + (config.translatePlayerMessages ? "开启" : "关闭"),
                x, 108, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "服务器消息翻译：" + (config.translateServerMessages ? "开启" : "关闭"),
                x, 126, 0xFFFFFF);
        context.drawTextWithShadow(textRenderer, "修改 JSON 后约 1 秒自动重新加载。",
                x, 152, 0xFFFF55);
        context.drawTextWithShadow(textRenderer, AutoLangConfig.getConfigFile().toAbsolutePath().toString(),
                x, 174, 0xA0A0A0);
        context.drawTextWithShadow(textRenderer, "API Key 已隐藏。",
                x, 196, 0xA0A0A0);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
