package dev.aqua.client.mixin;

import net.minecraft.client.render.GameRenderer;
//#if MC >= 1.21.9
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.gen.Invoker;
//#endif
import org.spongepowered.asm.mixin.Mixin;

/** Доступ к renderWorld, чтобы вызвать второй проход рендера мира для Pearl Cam. */
@Mixin(GameRenderer.class)
public interface GameRendererAccessor {
    //#if MC >= 1.21.9
    @Invoker("renderWorld")
    void aqua$renderWorld(RenderTickCounter tickCounter);
    //#endif
}
