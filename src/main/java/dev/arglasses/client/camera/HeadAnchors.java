package dev.arglasses.client.camera;

import com.mojang.logging.LogUtils;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** 客户端模型可提供实际骨骼坐标，其他模型使用可插值的眼位与实体尺寸。 */
public final class HeadAnchors {
    public record Head(Vec3 center,double radius) {}
    @FunctionalInterface public interface Provider { Head head(LivingEntity entity,float partial); }
    private static final CopyOnWriteArrayList<Provider> PROVIDERS=new CopyOnWriteArrayList<>();
    private HeadAnchors() {}
    public static void register(Provider provider) { PROVIDERS.addIfAbsent(provider); }

    public static Head locate(LivingEntity entity,float partial) {
        for (var provider:PROVIDERS) {
            try {
                var head=provider.head(entity,partial);
                if (head!=null && head.center()!=null && Double.isFinite(head.center().lengthSqr())
                        && head.center().distanceToSqr(entity.position())<=64
                        && Double.isFinite(head.radius()) && head.radius()>0 && head.radius()<=3) return head;
            } catch (RuntimeException | LinkageError ex) {
                PROVIDERS.remove(provider);
                LogUtils.getLogger().warn("Disabled head anchor provider",ex);
            }
        }
        float height=entity.getBbHeight();
        double offset=Math.clamp(height*.045,.025,.15);
        return new Head(entity.getEyePosition(partial).subtract(0,offset,0),
                Math.clamp(entity.getBbWidth()*.40,.11,1.2));
    }
}
