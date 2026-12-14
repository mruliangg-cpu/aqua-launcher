package dev.ulian.aquasession.net;
//#if MC >= 1.21.11

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.state.NetworkState;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.listener.ClientConfigurationPacketListener;
import net.minecraft.network.listener.ClientLoginPacketListener;
import net.minecraft.network.listener.ClientPlayPacketListener;
import net.minecraft.network.listener.ClientQueryPacketListener;
import net.minecraft.network.listener.ServerConfigurationPacketListener;
import net.minecraft.network.listener.ServerHandshakePacketListener;
import net.minecraft.network.listener.ServerLoginPacketListener;
import net.minecraft.network.listener.ServerPlayPacketListener;
import net.minecraft.network.listener.ServerQueryPacketListener;
import net.minecraft.network.state.ConfigurationStates;
import net.minecraft.network.state.HandshakeStates;
import net.minecraft.network.state.LoginStates;
import net.minecraft.network.state.PlayStateFactories;
import net.minecraft.network.state.QueryStates;
import net.minecraft.registry.DynamicRegistryManager;

/** Vanilla network states used by the guest connection. */
public final class Protocols {
    private Protocols() {}

    private static volatile NetworkState<ClientPlayPacketListener> playS2C;
    private static volatile NetworkState<ServerPlayPacketListener> playC2S;

    /** Current registries of the host connection (what the real server sent). */
    public static DynamicRegistryManager registries() {
        ClientPlayNetworkHandler handler = MinecraftClient.getInstance().getNetworkHandler();
        if (handler == null) throw new IllegalStateException("Host is not in a world");
        return handler.getRegistryManager();
    }

    private static RegistryByteBuf wrap(io.netty.buffer.ByteBuf buf) {
        return new RegistryByteBuf(buf, registries());
    }

    public static NetworkState<ServerHandshakePacketListener> handshakeC2S() {
        return HandshakeStates.C2S;
    }

    public static NetworkState<ServerQueryPacketListener> queryC2S() {
        return QueryStates.C2S;
    }

    public static NetworkState<ClientQueryPacketListener> queryS2C() {
        return QueryStates.S2C;
    }

    public static NetworkState<ServerLoginPacketListener> loginC2S() {
        return LoginStates.C2S;
    }

    public static NetworkState<ClientLoginPacketListener> loginS2C() {
        return LoginStates.S2C;
    }

    public static NetworkState<ServerConfigurationPacketListener> configC2S() {
        return ConfigurationStates.C2S;
    }

    public static NetworkState<ClientConfigurationPacketListener> configS2C() {
        return ConfigurationStates.S2C;
    }

    public static NetworkState<ClientPlayPacketListener> playS2C() {
        NetworkState<ClientPlayPacketListener> s = playS2C;
        if (s == null) {
            s = PlayStateFactories.S2C.bind(Protocols::wrap);
            playS2C = s;
        }
        return s;
    }

    public static NetworkState<ServerPlayPacketListener> playC2S() {
        NetworkState<ServerPlayPacketListener> s = playC2S;
        if (s == null) {
            s = PlayStateFactories.C2S.bind(Protocols::wrap, () -> true);
            playC2S = s;
        }
        return s;
    }
}

//#endif