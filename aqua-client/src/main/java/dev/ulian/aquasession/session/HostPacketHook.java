package dev.ulian.aquasession.session;
//#if MC >= 1.21.11

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientConfigurationNetworkHandler;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;

/**
 * Hands every packet the host receives to the session, on the main thread, exactly after the
 * host's own client applied it — so a guest's snapshot and the live stream never miss a packet.
 */
public final class HostPacketHook {
    private HostPacketHook() {}

    private static final ThreadLocal<Packet<?>> DEFERRED = new ThreadLocal<>();

    public static void clearDeferred() {
        DEFERRED.remove();
    }

    public static void markDeferred(Packet<?> packet) {
        DEFERRED.set(packet);
    }

    private static int kind(PacketListener listener) {
        if (listener instanceof ClientPlayNetworkHandler h) {
            return isMain(h) ? 1 : 0;
        }
        if (listener instanceof ClientConfigurationNetworkHandler) return 2;
        return 0;
    }

    private static boolean isMain(ClientPlayNetworkHandler h) {
        return MinecraftClient.getInstance().getNetworkHandler() == h;
    }

    /** Called on the network thread after channelRead0. */
    public static void afterNetworkThread(PacketListener listener, Packet<?> packet) {
        if (DEFERRED.get() == packet) {
            DEFERRED.remove();
            return; // will be reported from the main thread once applied
        }
        DEFERRED.remove();
        if (!(listener instanceof ClientPlayNetworkHandler) && !(listener instanceof ClientConfigurationNetworkHandler)) return;
        MinecraftClient.getInstance().execute(() -> dispatch(listener, packet));
    }

    /** Called on the main thread after a deferred packet was applied. */
    public static void afterApplied(PacketListener listener, Packet<?> packet) {
        dispatch(listener, packet);
    }

    private static void dispatch(PacketListener listener, Packet<?> packet) {
        int kind = kind(listener);
        if (kind == 0) return;
        try {
            SessionManager.get().onHostPacket(kind == 1, packet);
        } catch (Throwable t) {
            SessionManager.LOGGER.warn("[AquaSession] failed to pass on {}", packet.getClass().getSimpleName(), t);
        }
    }
}

//#endif