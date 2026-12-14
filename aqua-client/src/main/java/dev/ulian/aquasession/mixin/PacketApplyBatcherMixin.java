package dev.ulian.aquasession.mixin;
//#if MC >= 1.21.11

import dev.ulian.aquasession.session.HostPacketHook;
import net.minecraft.network.PacketApplyBatcher;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PacketApplyBatcher.class)
public abstract class PacketApplyBatcherMixin {
    /** Remembers that this packet will be applied later on the main thread. */
    @Inject(method = "add", at = @At("HEAD"))
    private <T extends PacketListener> void aquasession$deferred(T listener, Packet<T> packet, CallbackInfo ci) {
        HostPacketHook.markDeferred(packet);
    }
}

//#endif