package dev.ulian.aquasession.mixin;
//#if MC >= 1.21.11

import dev.ulian.aquasession.session.HostPacketHook;
import dev.ulian.aquasession.session.SessionManager;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.packet.Packet;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientConnection.class)
public abstract class ClientConnectionMixin {

    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"))
    private void aquasession$beforeRead(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        HostPacketHook.clearDeferred();
    }

    /** Packets handled directly on the network thread (not deferred to the main thread). */
    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/packet/Packet;)V", at = @At("RETURN"))
    private void aquasession$afterRead(ChannelHandlerContext ctx, Packet<?> packet, CallbackInfo ci) {
        HostPacketHook.afterNetworkThread(((ClientConnection) (Object) this).getPacketListener(), packet);
    }

    /** While a guest controls the player, the host's own gameplay packets are held back. */
    @Inject(method = "send(Lnet/minecraft/network/packet/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), cancellable = true)
    private void aquasession$onSend(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (SessionManager.get().shouldBlockHostPacket((ClientConnection) (Object) this, packet)) {
            ci.cancel();
        }
    }
}

//#endif