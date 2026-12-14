package dev.ulian.aquasession.mixin;
//#if MC >= 1.21.11

import dev.ulian.aquasession.session.SessionManager;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
    /** No attacking, using, hotbar or inventory on the host while the guest is in control. */
    @Inject(method = "handleInputEvents", at = @At("HEAD"), cancellable = true)
    private void aquasession$blockInput(CallbackInfo ci) {
        if (SessionManager.get().isControlled()) ci.cancel();
    }
}

//#endif