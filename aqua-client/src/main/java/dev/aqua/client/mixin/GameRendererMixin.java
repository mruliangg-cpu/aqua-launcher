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
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    //#if MC >= 1.21.9
    @Unique private static net.minecraft.client.gl.Framebuffer aqua$pearlFb;

    /**
     * Pearl Cam: рендерим мир с точки эндерперла в СКРЫТЫЙ буфер (подменяя mc.framebuffer),
     * затем выводим его текстуру в прямоугольник окошка через drawBlit под GUI-scissor.
     * Основной экран (рука и т.п.) не затрагивается.
     */
    @Inject(method = "renderWorld", at = @At("TAIL"))
    private void aqua$pearlCam(RenderTickCounter tickCounter, CallbackInfo ci) {
        if (PearlCamRender.inPass) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        net.minecraft.client.gl.Framebuffer main = mc.getFramebuffer();
        try {
            if (!PearlCamRender.prepare()) return;
            PearlCamRender.inPass = true;
            int w = main.textureWidth, h = main.textureHeight;
            if (w <= 0 || h <= 0) return;
            if (aqua$pearlFb == null) {
                aqua$pearlFb = new net.minecraft.client.gl.SimpleFramebuffer("pearlcam", w, h, true);
            } else if (aqua$pearlFb.textureWidth != w || aqua$pearlFb.textureHeight != h) {
                aqua$pearlFb.resize(w, h);
            }
            // рендер мира в скрытый буфер
            ((dev.aqua.client.mixin.MinecraftClientAccessor) (Object) mc).aqua$setFramebuffer(aqua$pearlFb);
            PearlCamRender.ACTIVE = true;
            ((dev.aqua.client.mixin.GameRendererAccessor) (Object) this).aqua$renderWorld(tickCounter);
            PearlCamRender.ACTIVE = false;
            ((dev.aqua.client.mixin.MinecraftClientAccessor) (Object) mc).aqua$setFramebuffer(main);
            // вывод буфера в окошко (scissor для GUI-draw работает)
            com.mojang.blaze3d.systems.RenderSystem.enableScissorForRenderTypeDraws(
                    PearlCamRender.scX, PearlCamRender.scY, PearlCamRender.scW, PearlCamRender.scH);
            main.drawBlit(aqua$pearlFb.getColorAttachmentView());
            com.mojang.blaze3d.systems.RenderSystem.disableScissorForRenderTypeDraws();
            PearlCamRender.shown = true;
        } catch (Throwable ignored) {
        } finally {
            PearlCamRender.ACTIVE = false;
            try { ((dev.aqua.client.mixin.MinecraftClientAccessor) (Object) mc).aqua$setFramebuffer(main); } catch (Throwable ignored) {}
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
