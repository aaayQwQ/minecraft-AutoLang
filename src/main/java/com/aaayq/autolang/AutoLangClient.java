package com.aaayq.autolang;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AutoLangClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("AutoLang");
    public static final AutoLangConfig CONFIG = new AutoLangConfig();

    private static Translator translator;

    @Override
    public void onInitializeClient() {
        CONFIG.load();
        translator = new Translator(CONFIG);

        // Use Fabric's receive-chat event. Original messages remain untouched.
        ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, parameters, receivedAt) -> {
            MinecraftClient client = MinecraftClient.getInstance();

            if (!CONFIG.enabled || CONFIG.apiKey.trim().isEmpty() || sender == null || client.player == null) {
                return;
            }

            String senderName = sender.getName();
            if (senderName.equalsIgnoreCase(client.getSession().getUsername())) {
                return;
            }

            translator.translate(message.getString(), senderName);
        });

        LOGGER.info("AutoLang client initialized.");
    }

    static void showTranslation(String sender, String translated) {
        MinecraftClient client = MinecraftClient.getInstance();
        client.execute(() -> {
            if (client.inGameHud != null && client.player != null) {
                Text line = Text.literal("↳ " + sender + ": " + translated)
                        .formatted(Formatting.GRAY);
                client.inGameHud.getChatHud().addMessage(line);
            }
        });
    }
}
