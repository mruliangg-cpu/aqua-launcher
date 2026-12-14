package dev.ulian.aquasession.session;
//#if MC >= 1.21.11

import dev.ulian.aquasession.net.Compression;
import dev.ulian.aquasession.net.PacketCodecs;
import dev.ulian.aquasession.net.Protocols;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.SharedConstants;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.packet.c2s.handshake.HandshakeC2SPacket;
import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.config.ReadyC2SPacket;
import net.minecraft.network.packet.c2s.login.EnterConfigurationC2SPacket;
import net.minecraft.network.packet.c2s.login.LoginHelloC2SPacket;
import net.minecraft.network.packet.c2s.play.AcknowledgeReconfigurationC2SPacket;
import net.minecraft.network.packet.c2s.query.QueryPingC2SPacket;
import net.minecraft.network.packet.c2s.query.QueryRequestC2SPacket;
import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import net.minecraft.network.packet.s2c.config.ReadyS2CPacket;
import net.minecraft.network.packet.s2c.login.LoginCompressionS2CPacket;
import net.minecraft.network.packet.s2c.login.LoginDisconnectS2CPacket;
import net.minecraft.network.packet.s2c.login.LoginSuccessS2CPacket;
import net.minecraft.network.packet.s2c.play.EnterReconfigurationS2CPacket;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.network.packet.s2c.query.PingResultS2CPacket;
import net.minecraft.network.packet.s2c.query.QueryResponseS2CPacket;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * One connected guest (second PC / friend). All methods except the constructor run on the
 * game's main thread.
 */
public final class GuestConnection {
    public enum Phase { HANDSHAKE, STATUS, LOGIN, CONFIG, LIVE, RECONFIG, CLOSED }

    private final Channel channel;
    private Phase phase = Phase.HANDSHAKE;
    private NetworkState<?> out;
    private boolean holding;
    private final List<Packet<?>> queue = new ArrayList<>();

    public String name = "Гость";
    int wrongCodes;
    private String handshakeHost;

    // Last view state sent while the guest only watches.
    Vec3d lastPos;
    float lastYaw = Float.NaN;
    float lastPitch = Float.NaN;
    int lastSlot = -1;
    int teleportId = 100000;

    public GuestConnection(Channel channel) {
        this.channel = channel;
    }

    public Phase phase() {
        return phase;
    }

    public boolean isLive() {
        return phase == Phase.LIVE;
    }

    /** The server address the guest typed (used to check the session code). */
    public String handshakeHost() {
        return handshakeHost;
    }

    public String address() {
        return String.valueOf(channel.remoteAddress());
    }

    // ------------------------------------------------------------------ sending

    /** Sends right now in the current outbound state. */
    public void sendNow(Packet<?> packet) {
        if (phase == Phase.CLOSED || out == null || !channel.isOpen()) return;
        channel.writeAndFlush(new PacketCodecs.Out(packet, out)).addListener(f -> {
            if (!f.isSuccess()) {
                SessionManager.LOGGER.debug("[AquaSession] could not send {}: {}", packet.getClass().getSimpleName(), String.valueOf(f.cause()));
            }
        });
    }

    /** Sends, or queues while the guest is switching protocol phase. */
    public void send(Packet<?> packet) {
        if (holding) {
            queue.add(packet);
        } else {
            sendNow(packet);
        }
    }

    private void flushQueue() {
        holding = false;
        while (!queue.isEmpty()) {
            Packet<?> p = queue.remove(0);
            sendNow(p);
            if (p instanceof ReadyS2CPacket || p instanceof EnterReconfigurationS2CPacket) {
                // The guest has to acknowledge this one before anything else can be sent.
                holding = true;
                return;
            }
        }
    }

    public void sendSystem(Text text) {
        if (phase == Phase.LIVE) send(new GameMessageS2CPacket(text, false));
    }

    public void sendActionBar(Text text) {
        if (phase == Phase.LIVE) send(new GameMessageS2CPacket(text, true));
    }

    public void kick(Text reason) {
        if (phase == Phase.CLOSED) return;
        if (out != null && channel.isOpen()) {
            Packet<?> packet = switch (phase) {
                case LOGIN -> new LoginDisconnectS2CPacket(reason);
                case CONFIG, LIVE, RECONFIG -> new DisconnectS2CPacket(reason);
                default -> null;
            };
            if (packet != null && !holding) {
                channel.writeAndFlush(new PacketCodecs.Out(packet, out)).addListener(ChannelFutureListener.CLOSE);
                return;
            }
        }
        channel.close();
    }

    // ------------------------------------------------------------- host phases

    /** The real server sent "start configuration" to the host: move the guest along. */
    void beginReconfiguration(EnterReconfigurationS2CPacket packet) {
        if (phase != Phase.LIVE) return;
        sendNow(packet);
        holding = true;
        phase = Phase.RECONFIG;
    }

    /** The host's configuration finished; the guest must ack before play packets. */
    void forwardConfigFinish(ReadyS2CPacket packet) {
        if (holding) {
            queue.add(packet);
        } else {
            sendNow(packet);
            holding = true;
        }
    }

    // ---------------------------------------------------------------- receiving

    public void handle(Packet<?> packet) {
        SessionManager manager = SessionManager.get();
        if (phase == Phase.CLOSED) return;

        if (packet instanceof HandshakeC2SPacket hs) {
            handshakeHost = hs.address();
            switch (hs.intendedState()) {
                case STATUS -> {
                    phase = Phase.STATUS;
                    out = Protocols.queryS2C();
                }
                default -> {
                    phase = Phase.LOGIN;
                    out = Protocols.loginS2C();
                    if (hs.protocolVersion() != SharedConstants.getProtocolVersion()) {
                        kick(Text.literal("§cНужен Minecraft " + SharedConstants.getGameVersion().name()
                                + "\n§7У тебя другая версия игры."));
                    }
                }
            }
            return;
        }

        if (packet instanceof QueryRequestC2SPacket) {
            sendNow(new QueryResponseS2CPacket(manager.statusMetadata()));
            return;
        }
        if (packet instanceof QueryPingC2SPacket ping) {
            channel.writeAndFlush(new PacketCodecs.Out(new PingResultS2CPacket(ping.getStartTime()), out))
                    .addListener(ChannelFutureListener.CLOSE);
            return;
        }

        if (packet instanceof LoginHelloC2SPacket hello) {
            name = hello.name();
            Text refusal = manager.joinRefusal(this);
            if (refusal != null) {
                kick(refusal);
                return;
            }
            // Turn on compression (chunks are big), then log the guest in as the host player.
            NetworkState<?> login = out;
            channel.eventLoop().execute(() -> {
                channel.writeAndFlush(new PacketCodecs.Out(new LoginCompressionS2CPacket(Compression.THRESHOLD), login));
                channel.pipeline().addAfter("splitter", "decompress", new Compression.Decompressor());
                channel.pipeline().addAfter("prepender", "compress", new Compression.Compressor());
            });
            sendNow(new LoginSuccessS2CPacket(manager.hostProfile()));
            return;
        }

        if (packet instanceof EnterConfigurationC2SPacket) {
            Text refusal = manager.joinRefusal(this);
            out = Protocols.configS2C();
            phase = Phase.CONFIG;
            if (refusal != null) {
                kick(refusal);
                return;
            }
            for (Packet<?> p : manager.configPackets()) sendNow(p);
            sendNow(ReadyS2CPacket.INSTANCE);
            holding = true;
            return;
        }

        if (packet instanceof ReadyC2SPacket) {
            out = Protocols.playS2C();
            if (phase == Phase.CONFIG) {
                Text refusal = manager.joinRefusal(this);
                if (refusal != null) {
                    phase = Phase.LIVE;
                    holding = false;
                    kick(refusal);
                    return;
                }
                queue.clear();
                for (Packet<?> p : Snapshot.build()) sendNow(p);
                phase = Phase.LIVE;
                holding = false;
                manager.onGuestJoined(this);
            } else {
                phase = Phase.LIVE;
                lastPos = null;
                flushQueue();
            }
            return;
        }

        if (packet instanceof AcknowledgeReconfigurationC2SPacket) {
            out = Protocols.configS2C();
            phase = Phase.RECONFIG;
            flushQueue();
            return;
        }

        if (phase == Phase.LIVE) {
            manager.onGuestPacket(this, packet);
        }
    }

    public void onClosed() {
        if (phase == Phase.CLOSED) return;
        boolean wasLive = phase == Phase.LIVE || phase == Phase.RECONFIG;
        phase = Phase.CLOSED;
        queue.clear();
        SessionManager.get().onGuestLeft(this, wasLive);
    }
}

//#endif