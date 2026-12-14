package dev.ulian.aquasession.mixin;
//#if MC >= 1.21.11

import dev.ulian.aquasession.session.SessionManager;
import net.minecraft.client.input.Input;
import net.minecraft.client.input.KeyboardInput;
import net.minecraft.util.PlayerInput;
import net.minecraft.util.math.Vec2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends Input {
    /** The host's WASD does nothing while the guest walks. */
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void aquasession$freeze(CallbackInfo ci) {
        if (SessionManager.get().isControlled()) {
            this.playerInput = PlayerInput.DEFAULT;
            this.movementVector = Vec2f.ZERO;
            ci.cancel();
        }
    }
}

//#endif