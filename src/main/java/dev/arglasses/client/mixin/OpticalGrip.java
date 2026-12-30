package dev.arglasses.client.mixin;
import dev.arglasses.ui.Calibration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 按每位玩家的实际同步装备混合佩戴动作。原版每帧先完成姿态计算，退出混合即恢复原动画。 */
@Mixin(PlayerModel.class)
abstract class OpticalGrip {
    @Inject(method="setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V",at=@At("RETURN"),require=0)
    private void xg$grip(LivingEntity who,float walk,float strength,float age,float yaw,float pitch,CallbackInfo ci){
        if(!(who instanceof net.minecraft.client.player.AbstractClientPlayer player)||who.swinging||who.isUsingItem())return;
        var motion=dev.arglasses.equipment.GlassesRenderLayer.motion(player);
        float blend=motion.blend(), lift=motion.lift();
        if(blend<=0)return;
        var m=(PlayerModel<?>)(Object)this;
        // 手持其他设备时保留该手原姿态，避免将机械鸟或武器抬到面部。
        boolean right=who.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT;
        if((right?who.getOffhandItem():who.getMainHandItem()).isEmpty()){
            m.leftArm.xRot+=blend*(-2.17f+.94f*lift-m.leftArm.xRot);
            m.leftArm.yRot+=(.12f+.17f*lift)*blend;m.leftArm.zRot+=.16f*blend;
        }
        if((right?who.getMainHandItem():who.getOffhandItem()).isEmpty()){
            m.rightArm.xRot+=blend*(-2.17f+.94f*lift-m.rightArm.xRot);
            m.rightArm.yRot-=(.12f+.17f*lift)*blend;m.rightArm.zRot-=.16f*blend;
        }
        m.leftSleeve.copyFrom(m.leftArm);
        m.rightSleeve.copyFrom(m.rightArm);
    }
}
