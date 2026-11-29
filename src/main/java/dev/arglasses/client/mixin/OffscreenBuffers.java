package dev.arglasses.client.mixin;

import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 访问离屏实例的天空几何缓冲，仅释放本模组创建的 LevelRenderer 所属的缓冲。 */
@Mixin(LevelRenderer.class)
public interface OffscreenBuffers {
    @Accessor("starBuffer") VertexBuffer arglassesStars();
    @Accessor("skyBuffer") VertexBuffer arglassesSky();
    @Accessor("darkBuffer") VertexBuffer arglassesDarkSky();
    @Accessor("cloudBuffer") VertexBuffer arglassesClouds();
}
