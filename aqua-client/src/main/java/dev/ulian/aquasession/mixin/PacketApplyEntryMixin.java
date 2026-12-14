package dev.ulian.aquasession.mixin;
//#if MC >= 1.21.11

import dev.ulian.aquasession.session.HostPacketHook;
import net.minecraft.network.listener.PacketListener;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.network.PacketApplyBatcher$Entry")
public abstract class PacketApplyEntryMixin {
    @Shadow
    public abstract PacketListener listener();

    @Shadow
    public abstract Packet<?> packet();

    /** Runs on the main thread right after the host's client applied the packet. */
    @Inject(method = "apply", at = @At("TAIL"))
    private void aquasession$afterApply(CallbackInfo ci) {
        HostPacketHook.afterApplied(listener(), packet());
    }
}

//#endif