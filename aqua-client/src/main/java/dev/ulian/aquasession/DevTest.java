package dev.ulian.aquasession;
//#if MC >= 1.21.11

import dev.ulian.aquasession.gui.SessionScreen;
import dev.ulian.aquasession.session.SessionManager;
import net.minecraft.client.MinecraftClient;

import java.nio.file.Files;
import java.nio.file.Path;

/** Automated end-to-end test hooks; only active when the JVM is started with -Daquasession.test.* flags. */
final class DevTest {
    private DevTest() {}

    private static int ticks;
    private static int joinTick = -1;
    private static int pendingSince = -1;
    private static final Path TOKEN_FILE = Path.of(System.getProperty("java.io.tmpdir"), "aquasession-test-token");

    static void tick(MinecraftClient client) {
        boolean host = Boolean.getBoolean("aquasession.test.host");
        String cmd = System.getProperty("aquasession.test.cmd");
        if (!host && cmd == null) return;
        if (client.player == null || client.getNetworkHandler() == null) return;
        ticks++;
        SessionManager s = SessionManager.get();
        if (host) {
            if (ticks == 40) client.setScreen(new SessionScreen(null));
            if (ticks == 100 && s.start()) {
                try {
                    Files.writeString(TOKEN_FILE, s.token());
                } catch (Exception ignored) {
                }
            }
            if (joinTick < 0 && !s.liveGuests().isEmpty()) joinTick = ticks;
            int j = joinTick < 0 ? -1 : ticks - joinTick;
            if (j == 20 && client.player.isDead()) {
                client.player.requestRespawn();
                client.setScreen(null);
            }
            // host walks around while the guest only watches
            if (j > 100 && j < 140) {
                client.player.setYaw(client.player.getYaw() + 3f);
                client.options.forwardKey.setPressed(true);
            } else if (j == 140) {
                client.options.forwardKey.setPressed(false);
            }
            if (j == 200) client.setScreen(new SessionScreen(null));
            if (s.pendingRequest() != null) {
                if (pendingSince < 0) pendingSince = ticks;
                if (ticks - pendingSince > 80) {
                    s.approveRequest();
                    pendingSince = -1;
                }
            }
            if (j == 900) client.setScreen(new SessionScreen(null));
            if (j == 1000) client.setScreen(null);
            if (ticks % 50 == 0) {
                SessionManager.LOGGER.info("[AquaSession-TEST] t={} j={} host pos={} yaw={} guests={} controlled={}", ticks, j,
                        client.player.getEntityPos(), (int) client.player.getYaw(), s.liveGuests().size(), s.isControlled());
            }
        }
        if (cmd != null) {
            int at = Integer.getInteger("aquasession.test.cmdAt", 400);
            String c = cmd;
            if (c.contains("{TOKEN}")) {
                try {
                    c = c.replace("{TOKEN}", Files.readString(TOKEN_FILE).trim());
                } catch (Exception ignored) {
                }
            }
            if (ticks == at - 100) client.getNetworkHandler().sendChatCommand("session take WRONG1");
            if (ticks == at) client.getNetworkHandler().sendChatCommand(c);
            if (ticks > at + 260 && ticks < at + 380) {
                client.options.forwardKey.setPressed(true);
                client.player.setYaw(client.player.getYaw() - 2f);
            } else if (ticks == at + 380) {
                client.options.forwardKey.setPressed(false);
            }
            if (ticks == at + 500) client.getNetworkHandler().sendChatCommand("session back");
            if (ticks == at + 520) client.getNetworkHandler().sendChatMessage("привет из гостевого клиента");
            if (ticks % 50 == 0) {
                SessionManager.LOGGER.info("[AquaSession-TEST] t={} guest pos={} yaw={}", ticks, client.player.getEntityPos(),
                        (int) client.player.getYaw());
            }
        }
    }
}

//#endif