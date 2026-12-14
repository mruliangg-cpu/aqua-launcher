package dev.ulian.aquasession;
//#if MC >= 1.21.11

import dev.ulian.aquasession.gui.SessionScreen;
import dev.ulian.aquasession.session.GuestConnection;
import dev.ulian.aquasession.session.SessionManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.Locale;

public final class AquaSession implements ClientModInitializer {
    public static KeyBinding OPEN_KEY;

    @Override
    public void onInitializeClient() {
        OPEN_KEY = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.aquasession.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, KeyBinding.Category.MULTIPLAYER));

        SessionManager session = SessionManager.get();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (OPEN_KEY.wasPressed()) openScreen(client);
            session.tick();
            DevTest.tick(client);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(session::onHostDisconnect));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> session.stop(Text.literal("Хост закрыл игру.")));

        // ".session" in chat opens the window; it never reaches the server.
        ClientSendMessageEvents.ALLOW_CHAT.register(message -> {
            String m = message.trim().toLowerCase(Locale.ROOT);
            if (m.equals(".session") || m.startsWith(".session ")) {
                String arg = m.length() > 8 ? m.substring(8).trim() : "";
                MinecraftClient client = MinecraftClient.getInstance();
                client.send(() -> runHostCommand(client, arg));
                return false;
            }
            return true;
        });
        // The [Разрешить]/[Отклонить] buttons in chat run "/aquasession accept|deny" locally.
        ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
            String c = command.trim().toLowerCase(Locale.ROOT);
            if (c.startsWith("aquasession")) {
                String arg = c.substring("aquasession".length()).trim();
                MinecraftClient client = MinecraftClient.getInstance();
                client.send(() -> runHostCommand(client, arg));
                return false;
            }
            return true;
        });

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.of("aquasession", "status"), (ctx, tickCounter) -> renderHud(ctx));
    }

    private static void runHostCommand(MinecraftClient client, String arg) {
        SessionManager s = SessionManager.get();
        switch (arg) {
            case "accept", "allow", "yes" -> s.approveRequest();
            case "deny", "no" -> s.denyRequest();
            case "take", "back" -> s.releaseControl(Text.literal("Ты забрал управление."));
            case "stop", "close" -> s.stop(Text.literal("Хост закрыл сессию."));
            default -> openScreen(client);
        }
    }

    private static void openScreen(MinecraftClient client) {
        if (client.currentScreen instanceof SessionScreen) {
            client.currentScreen.close();
        } else {
            client.setScreen(new SessionScreen(client.currentScreen));
        }
    }

    /** Small status line in the corner (only visible to the host, never sent to anyone). */
    private static void renderHud(DrawContext ctx) {
        SessionManager s = SessionManager.get();
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!s.isRunning() || mc.options.hudHidden) return;
        String line;
        int color;
        GuestConnection ctrl = s.controller();
        GuestConnection req = s.pendingRequest();
        if (ctrl != null) {
            line = "● Управляет " + ctrl.name + " — .session, чтобы забрать";
            color = 0xFFFFB648;
        } else if (req != null) {
            line = "● " + req.name + " просит управление — .session accept";
            color = 0xFF8EC5FF;
        } else {
            int n = s.liveGuests().size();
            if (n == 0) return;
            line = "● Сессия: смотрят " + n;
            color = 0xFF4BE08A;
        }
        int w = mc.textRenderer.getWidth(line);
        ctx.fill(4, 4, 12 + w, 18, 0x99000000);
        ctx.drawText(mc.textRenderer, line, 8, 7, color, false);
    }
}

//#endif