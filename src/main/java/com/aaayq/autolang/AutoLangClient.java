package com.aaayq.autolang;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.logging.Logger;

public final class AutoLangClient implements ClientModInitializer {
    public static final Logger LOGGER = Logger.getLogger("AutoLang");
    public static final AutoLangConfig CONFIG = new AutoLangConfig();

    private static Translator translator;
    private static KeyBinding openConfigKey;

    @Override
    public void onInitializeClient() {
        CONFIG.load();
        translator = new Translator(CONFIG);

        // GLFW_KEY_K is 75. Use the numeric key code to avoid a direct LWJGL import.
        openConfigKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.autolang.open_config",
                InputUtil.Type.KEYSYM,
                75,
                "category.autolang"
        ));

        // The K shortcut works even when Mod Menu is not installed.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openConfigKey.wasPressed()) {
                client.setScreen(new AutoLangConfigScreen(client.currentScreen));
            }
        });

        // Normal player-to-player chat.
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, parameters, receivedAt) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (!CONFIG.enabled || client.player == null) {
                return;
            }

            String senderName = sender == null ? "Server" : sender.getName();
            if (sender != null && senderName.equalsIgnoreCase(client.getSession().getUsername())) {
                return;
            }
            translator.translate(message.getString(), senderName);
        });

        // Server notices, join messages and moderation notices arrive as GAME messages.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (!CONFIG.enabled || !CONFIG.translateServerMessages || overlay || client.player == null) {
                return;
            }
            translator.translate(message.getString(), "Server");
        });

        LOGGER.info("AutoLang initialized. Press K to open settings.");
    }

    static void showTranslation(String sender, String translated) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null && client.player != null) {
                Text line = Text.literal("[AutoLang] " + sender + ": " + translated)
                        .formatted(Formatting.GRAY);
                client.inGameHud.getChatHud().addMessage(line);
            }
        });
    }

    static void showStatus(String message, Formatting color) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null && client.player != null) {
                client.inGameHud.getChatHud().addMessage(
                        Text.literal("[AutoLang] " + message).formatted(color)
                );
            }
        });
    }
}
