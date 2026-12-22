package dev.aqua.client.mixin;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
//#if MC >= 1.21.9
import net.minecraft.client.session.Session;
//#else
import net.minecraft.client.util.Session;
//#endif
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Позволяет менять игровую сессию (смена пиратского аккаунта) и подменять фреймбуфер (Pearl Cam). */
@Mixin(MinecraftClient.class)
public interface MinecraftClientAccessor {
    @Mutable
    @Accessor("session")
    void aqua$setSession(Session session);

    @Mutable
    @Accessor("framebuffer")
    void aqua$setFramebuffer(Framebuffer framebuffer);
}
