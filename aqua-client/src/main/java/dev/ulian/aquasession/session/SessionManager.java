package dev.ulian.aquasession.session;
//#if MC >= 1.21.11

import com.mojang.authlib.GameProfile;
import dev.ulian.aquasession.net.NetUtil;
import dev.ulian.aquasession.net.SessionServer;
import dev.ulian.aquasession.net.Upnp;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.BundlePacket;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.CloseHandledScreenC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.HandSwingC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.network.packet.s2c.play.CommonPlayerSpawnInfo;
import net.minecraft.network.packet.s2c.config.ReadyS2CPacket;
import net.minecraft.network.packet.s2c.play.EnterReconfigurationS2CPacket;
import net.minecraft.network.packet.s2c.play.GameJoinS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerRespawnS2CPacket;
import net.minecraft.network.packet.s2c.play.UpdateSelectedSlotS2CPacket;
import net.minecraft.server.ServerMetadata;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;

/** The shared session: records what the host receives, serves guests and hands over control. */
public final class SessionManager {
    public static final Logger LOGGER = LoggerFactory.getLogger("AquaSession");
    private static final SessionManager INSTANCE = new SessionManager();
    /** 25565 lets the domain work without ":port"; falls back to 25599+ if busy. */
    public static final int DEFAULT_PORT = 25565;
    private static final int FALLBACK_PORT = 25599;
    private static final int MAX_GUESTS = 8;
    private static final int MAX_WRONG_CODES = 3;

    public static SessionManager get() {
        return INSTANCE;
    }

    private final MinecraftClient mc = MinecraftClient.getInstance();

    // ---- recorder (always on, so a session can start at any time)
    private final List<Packet<?>> configRecord = new ArrayList<>();
    private boolean hostInConfig;
    private GameJoinS2CPacket lastJoin;
    private CommonPlayerSpawnInfo lastSpawnInfo;
    private final Map<Class<?>, Packet<?>> latest = new LinkedHashMap<>();

    // ---- session
    private SessionServer server;
    private String token;
    private int port;
    private volatile String lanAddress;
    private volatile String publicAddress;
    private volatile String internetStatus = "";
    private final List<GuestConnection> guests = new CopyOnWriteArrayList<>();
    private GuestConnection controller;
    private GuestConnection pendingRequest;
    private volatile String lanIp;
    private volatile String publicIp;
    private boolean showMessages = true;

    // ---- control
    private Vec3d ctrlPos;
    private float ctrlYaw;
    private float ctrlPitch;
    private boolean ctrlHasLook;
    /** True while a guest packet is being passed to the real server (so it is not blocked). */
    private boolean passing;

    private SessionManager() {}

    // ================================================================ state

    public boolean isRunning() {
        return server != null;
    }

    public boolean isControlled() {
        return controller != null;
    }

    public GuestConnection controller() {
        return controller;
    }

    public String token() {
        return token;
    }

    public String takeCommand() {
        return "/session take " + token;
    }

    public GuestConnection pendingRequest() {
        return pendingRequest != null && pendingRequest.isLive() ? pendingRequest : null;
    }

    /** The session's own domain, e.g. "k7m2qd-192-168-1-5.sslip.io" (wildcard DNS, resolves to the IP inside). */
    private String domainFor(String ip) {
        if (ip == null) return null;
        String host = token.toLowerCase(Locale.ROOT) + "-" + ip.replace('.', '-') + ".sslip.io";
        return port == 25565 ? host : host + ":" + port;
    }

    private String rawFor(String ip) {
        if (ip == null) return null;
        return port == 25565 ? ip : ip + ":" + port;
    }

    /** Address for a second PC in the same network. */
    public String lanAddress() {
        return domainFor(lanIp);
    }

    /** Same, as a plain IP (if the router's DNS blocks the domain). */
    public String lanRawAddress() {
        return rawFor(lanIp);
    }

    /** Address for a friend over the internet (only when the router allowed UPnP). */
    public String publicAddress() {
        return domainFor(publicIp);
    }

    public String publicRawAddress() {
        return rawFor(publicIp);
    }

    public String internetStatus() {
        return internetStatus;
    }

    public List<GuestConnection> liveGuests() {
        List<GuestConnection> list = new ArrayList<>();
        for (GuestConnection g : guests) if (g.isLive()) list.add(g);
        return list;
    }

    public boolean showMessages() {
        return showMessages;
    }

    public void setShowMessages(boolean show) {
        showMessages = show;
    }

    // ============================================================ start / stop

    public boolean start() {
        if (isRunning()) return true;
        if (mc.getNetworkHandler() == null || mc.player == null) {
            hostMessage(Text.literal("Зайди на сервер, чтобы создать сессию.").formatted(Formatting.RED), true);
            return false;
        }
        token = randomToken();
        server = new SessionServer();
        try {
            port = server.start(DEFAULT_PORT, FALLBACK_PORT);
        } catch (Exception e) {
            LOGGER.error("[AquaSession] could not open port", e);
            server = null;
            hostMessage(Text.literal("Не получилось открыть порт: " + e.getMessage()).formatted(Formatting.RED), true);
            return false;
        }
        lanIp = NetUtil.lanAddress();
        publicIp = null;
        internetStatus = "Открываю порт для интернета (UPnP)...";
        final int p = port;
        Thread t = new Thread(() -> {
            String ip = Upnp.open(p, "Aqua Session");
            if (!isRunning() || port != p) {
                Upnp.close(p);
                return;
            }
            if (ip != null) {
                publicIp = ip;
                internetStatus = "Для друга из другой сети:";
            } else {
                internetStatus = "Для друга из другой сети нужен UPnP или проброс порта " + p;
            }
        }, "AquaSession-UPnP");
        t.setDaemon(true);
        t.start();
        hostMessage(Text.literal("Сессия создана: ").formatted(Formatting.AQUA)
                .append(Text.literal(lanAddress()).formatted(Formatting.WHITE)), false);
        LOGGER.info("[AquaSession] session started on port {}", port);
        return true;
    }

    public void stop(Text reason) {
        if (!isRunning()) return;
        releaseControl(null);
        pendingRequest = null;
        for (GuestConnection g : guests) g.kick(reason);
        guests.clear();
        SessionServer s = server;
        server = null;
        final int p = port;
        s.stop();
        if (publicIp != null) {
            Thread t = new Thread(() -> Upnp.close(p), "AquaSession-UPnP-close");
            t.setDaemon(true);
            t.start();
        }
        publicIp = null;
        lanIp = null;
        LOGGER.info("[AquaSession] session closed");
    }

    private static String randomToken() {
        String letters = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder();
        java.security.SecureRandom r = new java.security.SecureRandom();
        for (int i = 0; i < 6; i++) sb.append(letters.charAt(r.nextInt(letters.length())));
        return sb.toString();
    }

    // ======================================================== host connection

    /** Is this the connection to the real server? */
    public boolean isHostConnection(ClientConnection connection) {
        ClientPlayNetworkHandler h = mc.getNetworkHandler();
        return h != null && h.getConnection() == connection;
    }

    /** Called (main thread) for every packet the host receives from the server, after the host handled it. */
    public void onHostPacket(boolean play, Packet<?> packet) {
        if (packet instanceof BundlePacket<?> bundle) {
            for (Packet<?> sub : bundle.getPackets()) onHostPacket(play, sub);
            return;
        }
        if (!play) {
            if (!hostInConfig) {
                hostInConfig = true;
                configRecord.clear();
            }
            if (PacketRules.recordConfig(packet)) configRecord.add(packet);
            if (!isRunning()) return;
            for (GuestConnection g : guests) {
                if (g.phase() != GuestConnection.Phase.RECONFIG) continue;
                if (packet instanceof ReadyS2CPacket ready) {
                    g.forwardConfigFinish(ready);
                } else if (PacketRules.forwardConfig(packet)) {
                    g.send(packet);
                }
            }
            return;
        }

        hostInConfig = false;
        if (packet instanceof GameJoinS2CPacket join) {
            lastJoin = join;
            lastSpawnInfo = null;
            latest.clear();
        } else if (packet instanceof PlayerRespawnS2CPacket respawn) {
            lastSpawnInfo = respawn.commonPlayerSpawnInfo();
        } else if (PacketRules.LATEST_PLAY.contains(packet.getClass())) {
            latest.put(packet.getClass(), packet);
        }

        if (!isRunning()) return;
        if (packet instanceof EnterReconfigurationS2CPacket reconfig) {
            releaseControl(Text.literal("Сервер переключает мир — управление вернулось к тебе."));
            for (GuestConnection g : guests) g.beginReconfiguration(reconfig);
            return;
        }
        if (!PacketRules.forwardToGuests(packet)) return;
        for (GuestConnection g : guests) {
            if (g.isLive()) g.send(packet);
        }
    }

    /** Called when the host leaves the server. */
    public void onHostDisconnect() {
        stop(Text.literal("Хост вышел с сервера. Сессия закрыта."));
        configRecord.clear();
        lastJoin = null;
        lastSpawnInfo = null;
        latest.clear();
        hostInConfig = false;
    }

    /** Should a packet the host's own client wants to send be blocked? */
    public boolean shouldBlockHostPacket(ClientConnection connection, Packet<?> packet) {
        if (passing || controller == null) return false;
        return PacketRules.isGameplay(packet) && isHostConnection(connection);
    }

    // ============================================================== for guests

    List<Packet<?>> configPackets() {
        return Collections.unmodifiableList(new ArrayList<>(configRecord));
    }

    GameJoinS2CPacket lastJoin() {
        return lastJoin;
    }

    CommonPlayerSpawnInfo lastSpawnInfo() {
        return lastSpawnInfo;
    }

    List<Packet<?>> latestPackets() {
        return new ArrayList<>(latest.values());
    }

    /**
     * Server-side session validation: why a guest cannot join, or null if it can.
     * This only checks the session itself (code, version, capacity). It says nothing about
     * whether anyone's client is clean — anti-cheat checks are a separate thing.
     */
    Text joinRefusal(GuestConnection guest) {
        if (!isRunning()) return Text.literal("Сессия закрыта.");
        if (!addressMatches(guest.handshakeHost())) {
            return Text.literal("Неверный адрес сессии.\nСкорее всего, хост пересоздал сессию — возьми у него новый адрес.");
        }
        if (liveGuests().size() >= MAX_GUESTS) return Text.literal("В сессии уже максимум игроков (" + MAX_GUESTS + ").");
        if (mc.getNetworkHandler() == null || mc.player == null || mc.world == null || lastJoin == null) {
            return Text.literal("Хост сейчас не в игре. Попробуй чуть позже.");
        }
        if (hostInConfig || configRecord.isEmpty()) {
            return Text.literal("Сервер сейчас переключает мир. Зайди через пару секунд.");
        }
        return null;
    }

    /** A session domain must carry this session's code; a plain IP is allowed (fallback when DNS is blocked). */
    private boolean addressMatches(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        int nul = h.indexOf('\0');
        if (nul >= 0) h = h.substring(0, nul);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.matches("[0-9.]+") || h.contains(":") || h.equals("localhost")) return true;
        return h.startsWith(token.toLowerCase(Locale.ROOT) + "-") || h.startsWith(token.toLowerCase(Locale.ROOT) + ".");
    }

    GameProfile hostProfile() {
        return mc.getGameProfile();
    }

    ServerMetadata statusMetadata() {
        ServerInfo info = mc.getCurrentServerEntry();
        String server = info != null ? info.address : "одиночный мир";
        String host = mc.getSession().getUsername();
        Text motd = Text.literal("Общая сессия ").formatted(Formatting.AQUA)
                .append(Text.literal("• " + host).formatted(Formatting.WHITE))
                .append(Text.literal("\n" + server).formatted(Formatting.GRAY));
        Optional<ServerMetadata.Favicon> icon = Optional.empty();
        if (info != null && info.getFavicon() != null) icon = Optional.of(new ServerMetadata.Favicon(info.getFavicon()));
        int online = liveGuests().size() + 1;
        return new ServerMetadata(motd,
                Optional.of(new ServerMetadata.Players(online + 4, online, List.of())),
                Optional.of(ServerMetadata.Version.create()),
                icon,
                false);
    }

    void onGuestJoined(GuestConnection guest) {
        if (!guests.contains(guest)) guests.add(guest);
        sessionMessage(Text.literal(guest.name + " подключился и смотрит твоими глазами.").formatted(Formatting.GREEN));
        guest.sendSystem(Text.literal("[Сессия] ").formatted(Formatting.AQUA)
                .append(Text.literal("Ты смотришь глазами " + mc.getSession().getUsername()
                        + ". Чтобы управлять — напиши /session take КОД, хост подтвердит.").formatted(Formatting.WHITE)));
    }

    void onGuestLeft(GuestConnection guest, boolean wasLive) {
        guests.remove(guest);
        if (pendingRequest == guest) pendingRequest = null;
        if (controller == guest) releaseControl(Text.literal(guest.name + " отключился — управление вернулось к тебе."));
        else if (wasLive) sessionMessage(Text.literal(guest.name + " отключился.").formatted(Formatting.GRAY));
    }

    void onGuestPacket(GuestConnection guest, Packet<?> packet) {
        if (packet instanceof CommandExecutionC2SPacket cmd) {
            onGuestCommand(guest, cmd.command());
            return;
        }
        if (packet instanceof ChatCommandSignedC2SPacket cmd) {
            onGuestCommand(guest, cmd.command());
            return;
        }
        if (packet instanceof ChatMessageC2SPacket chat) {
            onGuestChat(guest, chat.chatMessage());
            return;
        }
        if (guest != controller || !PacketRules.isGameplay(packet)) return;
        ClientPlayNetworkHandler handler = mc.getNetworkHandler();
        if (handler == null) return;
        applyToHost(packet);
        passing = true;
        try {
            handler.getConnection().send(packet);
        } finally {
            passing = false;
        }
    }

    private void onGuestCommand(GuestConnection guest, String command) {
        String trimmed = command.trim();
        String[] parts = trimmed.split("\\s+");
        if (parts.length > 0 && parts[0].equalsIgnoreCase("session")) {
            String sub = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
            switch (sub) {
                case "take" -> {
                    String code = parts.length > 2 ? parts[2] : "";
                    if (!code.equalsIgnoreCase(token)) {
                        guest.wrongCodes++;
                        if (guest.wrongCodes >= MAX_WRONG_CODES) {
                            guest.kick(Text.literal("Слишком много неверных кодов."));
                            sessionMessage(Text.literal(guest.name + " ввёл неверный код " + MAX_WRONG_CODES + " раза и был отключён.").formatted(Formatting.RED));
                        } else {
                            guest.sendSystem(Text.literal("[Сессия] Неверный код. Осталось попыток: "
                                    + (MAX_WRONG_CODES - guest.wrongCodes)).formatted(Formatting.RED));
                        }
                        return;
                    }
                    if (controller == guest) {
                        guest.sendSystem(Text.literal("[Сессия] Ты уже управляешь.").formatted(Formatting.GRAY));
                        return;
                    }
                    requestControl(guest);
                }
                case "back", "leave", "give", "return" -> {
                    if (pendingRequest == guest) {
                        pendingRequest = null;
                        guest.sendSystem(Text.literal("[Сессия] Запрос отменён.").formatted(Formatting.GRAY));
                    } else if (controller == guest) {
                        releaseControl(Text.literal(guest.name + " вернул тебе управление."));
                    } else {
                        guest.sendSystem(Text.literal("[Сессия] Ты и так только смотришь.").formatted(Formatting.GRAY));
                    }
                }
                default -> guest.sendSystem(Text.literal("[Сессия] /session take КОД — попросить управление, /session back — вернуть.")
                        .formatted(Formatting.AQUA));
            }
            return;
        }
        if (guest == controller) {
            ClientPlayNetworkHandler handler = mc.getNetworkHandler();
            if (handler != null) handler.sendChatCommand(trimmed);
        } else {
            guest.sendSystem(Text.literal("[Сессия] Сейчас ты только смотришь. Чтобы управлять, напиши /session take КОД")
                    .formatted(Formatting.YELLOW));
        }
    }

    /** The guest gave the right code: the host still has to approve. */
    private void requestControl(GuestConnection guest) {
        pendingRequest = guest;
        guest.sendSystem(Text.literal("[Сессия] Код верный. Ждём, пока хост разрешит управление...").formatted(Formatting.AQUA));
        Text allow = Text.literal("[Разрешить]").formatted(Formatting.GREEN, Formatting.BOLD)
                .styled(st -> st.withClickEvent(new net.minecraft.text.ClickEvent.RunCommand("aquasession accept")));
        Text deny = Text.literal("[Отклонить]").formatted(Formatting.RED, Formatting.BOLD)
                .styled(st -> st.withClickEvent(new net.minecraft.text.ClickEvent.RunCommand("aquasession deny")));
        hostMessage(Text.literal("[Сессия] ").formatted(Formatting.AQUA)
                .append(Text.literal(guest.name + " просит управление. ").formatted(Formatting.GOLD))
                .append(allow).append(Text.literal("  ")).append(deny)
                .append(Text.literal("  (или Right Shift)").formatted(Formatting.GRAY)), true);
        if (mc.getToastManager() != null) {
            net.minecraft.client.toast.SystemToast.show(mc.getToastManager(),
                    net.minecraft.client.toast.SystemToast.Type.PERIODIC_NOTIFICATION,
                    Text.literal("Запрос управления"), Text.literal(guest.name + " — открой Right Shift"));
        }
    }

    /** Host pressed "Разрешить". */
    public void approveRequest() {
        GuestConnection g = pendingRequest();
        pendingRequest = null;
        if (g == null) {
            hostMessage(Text.literal("[Сессия] Нет активного запроса.").formatted(Formatting.GRAY), true);
            return;
        }
        giveControl(g);
    }

    /** Host pressed "Отклонить". */
    public void denyRequest() {
        GuestConnection g = pendingRequest();
        pendingRequest = null;
        if (g == null) return;
        g.sendSystem(Text.literal("[Сессия] Хост отклонил запрос.").formatted(Formatting.RED));
        sessionMessage(Text.literal("Запрос " + g.name + " отклонён.").formatted(Formatting.GRAY));
    }

    private void onGuestChat(GuestConnection guest, String message) {
        if (guest == controller) {
            ClientPlayNetworkHandler handler = mc.getNetworkHandler();
            if (handler != null) handler.sendChatMessage(message);
            return;
        }
        Text line = Text.literal("[Сессия] ").formatted(Formatting.AQUA)
                .append(Text.literal(guest.name + ": ").formatted(Formatting.GRAY))
                .append(Text.literal(message).formatted(Formatting.WHITE));
        hostMessage(line, true);
        for (GuestConnection g : guests) g.sendSystem(line);
    }

    // ================================================================ control

    public void giveControl(GuestConnection guest) {
        if (controller == guest) {
            guest.sendSystem(Text.literal("[Сессия] Ты уже управляешь.").formatted(Formatting.GRAY));
            return;
        }
        ClientPlayerEntity player = mc.player;
        if (player == null) return;
        if (controller != null) {
            controller.sendSystem(Text.literal("[Сессия] Управление забрал " + guest.name + ".").formatted(Formatting.YELLOW));
            controller.lastPos = null;
        }
        controller = guest;
        ctrlPos = player.getEntityPos();
        ctrlYaw = player.getYaw();
        ctrlPitch = player.getPitch();
        ctrlHasLook = true;
        // Fresh view + inventory so both sides agree when control starts.
        guest.lastPos = null;
        Snapshot.sendViewSync(guest, player, true);
        mc.options.attackKey.setPressed(false);
        mc.options.useKey.setPressed(false);
        if (mc.currentScreen != null && !(mc.currentScreen instanceof dev.ulian.aquasession.gui.SessionScreen)) {
            mc.setScreen(null);
        }
        sessionMessage(Text.literal(guest.name + " взял управление. Забрать обратно — Right Shift.").formatted(Formatting.GOLD));
        guest.sendSystem(Text.literal("[Сессия] ").formatted(Formatting.AQUA)
                .append(Text.literal("Хост разрешил — ты управляешь! Вернуть: /session back").formatted(Formatting.GREEN)));
    }

    /** Gives control back to the host. Pass null for no message. */
    public void releaseControl(Text message) {
        if (controller == null) return;
        GuestConnection old = controller;
        controller = null;
        old.lastPos = null;
        ctrlPos = null;
        if (old.isLive()) {
            old.sendSystem(Text.literal("[Сессия] Управление у хоста, ты снова смотришь.").formatted(Formatting.YELLOW));
        }
        if (message != null) sessionMessage(message.copy().formatted(Formatting.GOLD));
    }

    /** Mirrors what the controlling guest does onto the host's player, so the host sees it. */
    private void applyToHost(Packet<?> packet) {
        ClientPlayerEntity player = mc.player;
        if (player == null) return;
        if (packet instanceof PlayerMoveC2SPacket move) {
            Vec3d cur = ctrlPos != null ? ctrlPos : player.getEntityPos();
            if (move.changesPosition()) {
                ctrlPos = new Vec3d(move.getX(cur.x), move.getY(cur.y), move.getZ(cur.z));
            }
            if (move.changesLook()) {
                ctrlYaw = move.getYaw(ctrlYaw);
                ctrlPitch = move.getPitch(ctrlPitch);
                ctrlHasLook = true;
            }
        } else if (packet instanceof UpdateSelectedSlotC2SPacket slot) {
            player.getInventory().setSelectedSlot(slot.getSelectedSlot());
        } else if (packet instanceof HandSwingC2SPacket swing) {
            player.swingHand(swing.getHand());
        } else if (packet instanceof CloseHandledScreenC2SPacket close) {
            if (player.currentScreenHandler != null && player.currentScreenHandler.syncId == close.getSyncId()
                    && player.currentScreenHandler != player.playerScreenHandler) {
                player.closeHandledScreen();
            }
        }
    }

    // ================================================================== tick

    public void tick() {
        if (!isRunning()) return;
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.getNetworkHandler() == null) return;

        if (controller != null) {
            if (!controller.isLive()) {
                if (controller.phase() == GuestConnection.Phase.CLOSED) releaseControl(null);
            } else if (ctrlPos != null) {
                player.setPosition(ctrlPos);
                if (ctrlHasLook) {
                    player.setYaw(ctrlYaw);
                    player.setPitch(ctrlPitch);
                    player.setHeadYaw(ctrlYaw);
                    player.setBodyYaw(ctrlYaw);
                }
                player.setVelocity(Vec3d.ZERO);
            }
        }

        for (GuestConnection g : guests) {
            if (!g.isLive() || g == controller) continue;
            Snapshot.sendViewSync(g, player, false);
            int slot = player.getInventory().getSelectedSlot();
            if (slot != g.lastSlot) {
                g.lastSlot = slot;
                g.send(new UpdateSelectedSlotS2CPacket(slot));
            }
        }
        if (controller != null && controller.isLive()) {
            controller.lastSlot = player.getInventory().getSelectedSlot();
        }
    }

    // ================================================================ messages

    /** Session event: shown to the host (if enabled). */
    public void sessionMessage(Text text) {
        hostMessage(Text.literal("[Сессия] ").formatted(Formatting.AQUA).append(text), false);
    }

    public void hostMessage(Text text, boolean always) {
        if (!always && !showMessages) return;
        if (mc.inGameHud != null) mc.inGameHud.getChatHud().addMessage(text);
    }
}

//#endif