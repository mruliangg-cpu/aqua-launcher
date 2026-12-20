package dev.aqua.client.mixin;

import dev.aqua.client.module.impl.FovChanger;
import dev.aqua.client.module.impl.Zoom;
import dev.aqua.client.render.PearlCamRender;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.GameRenderer;
//#if MC >= 1.21.9
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
//#endif
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    //#if MC >= 1.21.9
    /** Pearl Cam: второй проход рендера мира с точки эндерперла, обрезанный scissor'ом в окошко. */
    @Inject(method = "renderWorld", at = @At("TAIL"))
    private void aqua$pearlCam(RenderTickCounter tickCounter, CallbackInfo ci) {
        if (PearlCamRender.inPass) return;
        try {
            if (!PearlCamRender.prepare()) return;
            PearlCamRender.inPass = true;
            com.mojang.blaze3d.systems.RenderSystem.enableScissorForRenderTypeDraws(
                    PearlCamRender.scX, PearlCamRender.scY, PearlCamRender.scW, PearlCamRender.scH);
            PearlCamRender.ACTIVE = true;
            ((dev.aqua.client.mixin.GameRendererAccessor) (Object) this).aqua$renderWorld(tickCounter);
            PearlCamRender.shown = true;
        } catch (Throwable ignored) {
        } finally {
            PearlCamRender.ACTIVE = false;
            try { com.mojang.blaze3d.systems.RenderSystem.disableScissorForRenderTypeDraws(); } catch (Throwable ignored) {}
            PearlCamRender.inPass = false;
        }
    }
    //#endif
    /** FOV Changer + Zoom. Только для мира (changingFov), рука остаётся нормальной. */
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    //#if MC >= 1.21.2
    private void aqua$fov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Float> cir) {
    //#else
    private void aqua$fov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Double> cir) {
    //#endif
        if (!changingFov) return;
        double fov = cir.getReturnValue();
        fov *= FovChanger.factor(MinecraftClient.getInstance().options.getFov().getValue());
        double div = Zoom.fovDivisor();
        if (div != 1.0) fov /= div;
        //#if MC >= 1.21.2
        cir.setReturnValue((float) fov);
        //#else
        cir.setReturnValue(fov);
        //#endif
    }
}
