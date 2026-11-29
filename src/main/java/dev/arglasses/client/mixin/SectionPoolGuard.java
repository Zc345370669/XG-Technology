package dev.arglasses.client.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.SectionBufferBuilderPool;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** 主世界及离屏区块调度器共用一个池，串行化取用检查和归还以保护原生队列。 */
@Mixin(SectionRenderDispatcher.class)
public final class SectionPoolGuard {
    @Shadow @Final private SectionBufferBuilderPool bufferPool;

    @WrapMethod(method="runTask")
    private void xgProtectBatch(Operation<Void> run) {
        synchronized (bufferPool) {
            run.call();
        }
    }

    @Mixin(SectionBufferBuilderPool.class)
    public static final class Return {
        @WrapMethod(method="release")
        private void xgProtectReturn(SectionBufferBuilderPack buffer,Operation<Void> release) {
            synchronized (this) {
                release.call(buffer);
            }
        }
    }
}
