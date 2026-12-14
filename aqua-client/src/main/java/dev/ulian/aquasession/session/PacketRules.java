package dev.ulian.aquasession.session;
//#if MC >= 1.21.11

import net.minecraft.network.packet.Packet;
import net.minecraft.network.packet.c2s.common.ClientOptionsC2SPacket;
import net.minecraft.network.packet.c2s.common.CommonPongC2SPacket;
import net.minecraft.network.packet.c2s.common.CookieResponseC2SPacket;
import net.minecraft.network.packet.c2s.common.CustomPayloadC2SPacket;
import net.minecraft.network.packet.c2s.common.KeepAliveC2SPacket;
import net.minecraft.network.packet.c2s.common.ResourcePackStatusC2SPacket;
import net.minecraft.network.packet.c2s.play.AcknowledgeChunksC2SPacket;
import net.minecraft.network.packet.c2s.play.AcknowledgeReconfigurationC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatCommandSignedC2SPacket;
import net.minecraft.network.packet.c2s.play.ChatMessageC2SPacket;
import net.minecraft.network.packet.c2s.play.CommandExecutionC2SPacket;
import net.minecraft.network.packet.c2s.play.DebugSubscriptionRequestC2SPacket;
import net.minecraft.network.packet.c2s.play.MessageAcknowledgmentC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerLoadedC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerSessionC2SPacket;
import net.minecraft.network.packet.c2s.play.QueryBlockNbtC2SPacket;
import net.minecraft.network.packet.c2s.play.QueryEntityNbtC2SPacket;
import net.minecraft.network.packet.c2s.play.TeleportConfirmC2SPacket;
import net.minecraft.network.packet.c2s.query.QueryPingC2SPacket;
import net.minecraft.network.packet.s2c.common.CookieRequestS2CPacket;
import net.minecraft.network.packet.s2c.common.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.common.DisconnectS2CPacket;
import net.minecraft.network.packet.s2c.common.ServerTransferS2CPacket;
import net.minecraft.network.packet.s2c.common.StoreCookieS2CPacket;
import net.minecraft.network.packet.s2c.config.FeaturesS2CPacket;
import net.minecraft.network.packet.s2c.common.SynchronizeTagsS2CPacket;
import net.minecraft.network.packet.s2c.common.ServerLinksS2CPacket;
import net.minecraft.network.packet.s2c.common.ResourcePackSendS2CPacket;
import net.minecraft.network.packet.s2c.common.ResourcePackRemoveS2CPacket;
import net.minecraft.network.packet.s2c.common.CustomReportDetailsS2CPacket;
import net.minecraft.network.packet.s2c.config.DynamicRegistriesS2CPacket;
import net.minecraft.network.packet.s2c.config.ResetChatS2CPacket;
import net.minecraft.network.packet.s2c.config.SelectKnownPacksS2CPacket;
import net.minecraft.network.packet.s2c.play.ChunkLoadDistanceS2CPacket;
import net.minecraft.network.packet.s2c.play.CommandTreeS2CPacket;
import net.minecraft.network.packet.s2c.play.DifficultyS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerSpawnPositionS2CPacket;
import net.minecraft.network.packet.s2c.play.ServerMetadataS2CPacket;
import net.minecraft.network.packet.s2c.play.SimulationDistanceS2CPacket;
import net.minecraft.network.packet.s2c.play.SynchronizeRecipesS2CPacket;
import net.minecraft.network.packet.s2c.play.UpdateTickRateS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldBorderInitializeS2CPacket;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;

import java.util.Set;

/** Which packets are forwarded, recorded or kept back. */
public final class PacketRules {
    private PacketRules() {}

    /**
     * Serverbound packets that belong to the connection itself (keep-alive, chat signing, chunk acks...).
     * The host always sends these; the guest's copies are dropped. Everything else is "gameplay".
     */
    private static final Set<Class<?>> PROTOCOL_C2S = Set.of(
            KeepAliveC2SPacket.class,
            CommonPongC2SPacket.class,
            TeleportConfirmC2SPacket.class,
            AcknowledgeChunksC2SPacket.class,
            AcknowledgeReconfigurationC2SPacket.class,
            ChatMessageC2SPacket.class,
            ChatCommandSignedC2SPacket.class,
            CommandExecutionC2SPacket.class,
            MessageAcknowledgmentC2SPacket.class,
            PlayerSessionC2SPacket.class,
            ClientOptionsC2SPacket.class,
            CustomPayloadC2SPacket.class,
            ResourcePackStatusC2SPacket.class,
            CookieResponseC2SPacket.class,
            PlayerLoadedC2SPacket.class,
            DebugSubscriptionRequestC2SPacket.class,
            QueryPingC2SPacket.class,
            QueryBlockNbtC2SPacket.class,
            QueryEntityNbtC2SPacket.class
    );

    public static boolean isGameplay(Packet<?> packet) {
        return !PROTOCOL_C2S.contains(packet.getClass());
    }

    /** Clientbound packets never forwarded to guests. */
    private static final Set<Class<?>> NEVER_FORWARD_S2C = Set.of(
            CustomPayloadS2CPacket.class,
            CookieRequestS2CPacket.class,
            StoreCookieS2CPacket.class,
            ServerTransferS2CPacket.class,
            DisconnectS2CPacket.class
    );

    public static boolean forwardToGuests(Packet<?> packet) {
        return !NEVER_FORWARD_S2C.contains(packet.getClass());
    }

    /** Configuration packets that describe the world (registries, tags...) and are replayed to new guests. */
    private static final Set<Class<?>> CONFIG_RECORDED = Set.of(
            FeaturesS2CPacket.class,
            SelectKnownPacksS2CPacket.class,
            DynamicRegistriesS2CPacket.class,
            SynchronizeTagsS2CPacket.class,
            ServerLinksS2CPacket.class,
            ResourcePackSendS2CPacket.class,
            ResourcePackRemoveS2CPacket.class,
            CustomReportDetailsS2CPacket.class,
            ResetChatS2CPacket.class
    );

    public static boolean recordConfig(Packet<?> packet) {
        return CONFIG_RECORDED.contains(packet.getClass());
    }

    /** Configuration packets that are passed on live while the host reconfigures. */
    public static boolean forwardConfig(Packet<?> packet) {
        return CONFIG_RECORDED.contains(packet.getClass())
                || packet instanceof net.minecraft.network.packet.s2c.common.KeepAliveS2CPacket
                || packet instanceof net.minecraft.network.packet.s2c.common.CommonPingS2CPacket;
    }

    /** Play packets of which only the newest copy matters; replayed to new guests. */
    public static final Set<Class<?>> LATEST_PLAY = Set.of(
            DifficultyS2CPacket.class,
            CommandTreeS2CPacket.class,
            SynchronizeRecipesS2CPacket.class,
            PlayerListHeaderS2CPacket.class,
            WorldBorderInitializeS2CPacket.class,
            ServerMetadataS2CPacket.class,
            SimulationDistanceS2CPacket.class,
            ChunkLoadDistanceS2CPacket.class,
            PlayerSpawnPositionS2CPacket.class,
            UpdateTickRateS2CPacket.class,
            WorldTimeUpdateS2CPacket.class
    );
}

//#endif