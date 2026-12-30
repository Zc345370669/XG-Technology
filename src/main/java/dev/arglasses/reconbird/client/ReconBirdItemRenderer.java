package dev.arglasses.reconbird.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.arglasses.ARGlasses;
import dev.arglasses.reconbird.registry.BirdItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** 全部物品场景复用一个原骨骼模型。资源重载后清理烘焙缓存，首次绘制才重建。 */
@EventBusSubscriber(modid = ARGlasses.ID, value = Dist.CLIENT)
public final class ReconBirdItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static ReconBirdItemRenderer renderer;
    private ReconBirdModel model;

    private ReconBirdItemRenderer(Minecraft mc) {
        super(mc.getBlockEntityRenderDispatcher(), mc.getEntityModels());
    }

    /**
     * 在本手物品的矩阵栈帧中加入取出惯性，保留原版攻击、格挡、换手的最终变换。
     * 不缓存玩家，也不替换第三方动作提供的摄像机矩阵。
     */
    private static class Grip implements IClientItemExtensions {
        @Override public boolean applyForgeHandTransform(PoseStack pose,net.minecraft.client.player.LocalPlayer player,
                net.minecraft.world.entity.HumanoidArm arm,ItemStack item,float partial,float equip,float swing){
            float side=arm==net.minecraft.world.entity.HumanoidArm.RIGHT?1:-1;
            float away=Math.clamp(equip,0,1);
            // 收放曲线在锁扣附近减速，不修改原版物品切换和攻击进度。
            float stage=away*away*(3-2*away);
            float raise=(float)Math.sin(Math.PI*stage);
            float press=(float)Math.sin(Math.PI*swing);
            float clock=(player.tickCount+partial)*.103f;
            float idle=(float)Math.sin(clock)*.005f*(1-away);
            if(item.is(BirdItems.RECON_BIRD.get())){
                pose.mulPose(Axis.YP.rotationDegrees(side*(22*raise-13*press)));
                pose.translate(side*(-.046+.08*raise),idle-.06*away,.042*press);
                pose.mulPose(Axis.ZP.rotationDegrees(side*(9*raise-4*press)));
                pose.mulPose(Axis.XP.rotationDegrees(-12*raise+7*press));
            }else if(item.is(dev.arglasses.sandbox.Desk.ITEM.get())){
                pose.mulPose(Axis.XP.rotationDegrees(16*raise-19*press));
                pose.translate(side*(-.025-.055*press),idle*.58-.08*raise,-.088*press);
                pose.mulPose(Axis.YP.rotationDegrees(side*(8*raise-6*press)));
            }else{
                var wave=dev.arglasses.scan.Targets.sweep();
                float scanning=wave==null?0:(float)Math.sin(Math.PI*Math.clamp(wave.elapsed(partial)/29.,0.,1.));
                pose.mulPose(Axis.XP.rotationDegrees(-26*raise+9*scanning));
                pose.translate(side*(-.032-.14*scanning),idle+.085*scanning,-.055*raise);
                pose.mulPose(Axis.YP.rotationDegrees(side*(18*raise+12*scanning)));
                pose.mulPose(Axis.ZP.rotationDegrees(side*(5*press-12*scanning)));
            }
            return false;
        }
    }

    @SubscribeEvent public static void extensions(RegisterClientExtensionsEvent event) {
        for(var kind:dev.arglasses.equipment.GlassesKind.values())
            event.registerItem(new Grip(),dev.arglasses.equipment.Equipment.stack(kind).getItem());
        event.registerItem(new Grip(),dev.arglasses.sandbox.Desk.ITEM.get());
        event.registerItem(new Grip() {
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new ReconBirdItemRenderer(Minecraft.getInstance());
                return renderer;
            }
        }, BirdItems.RECON_BIRD.get());
    }

    @SubscribeEvent public static void reloading(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> {
            if (renderer != null) renderer.onResourceManagerReload(manager);
        });
    }

    @Override public void onResourceManagerReload(ResourceManager manager) { model = null; }

    private static float latch=1;
    /** 只对本次手部绘制解锁。GUI 与同一帧的其他物品始终使用收纳姿态。 */
    public static void inHand(float folded,Runnable paint){
        float saved=latch;
        try{latch=folded;paint.run();}finally{latch=saved;}
    }
    @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        if (model == null) {
            model = new ReconBirdModel(Minecraft.getInstance().getEntityModels().bakeLayer(ReconBirdModel.LAYER));
        }
        model.foldForItem(latch);
        pose.pushPose();
        try {
            // 原版自定义物品坐标原点是方块下角；原模型 Y 轴朝下、面向 -Z。
            pose.translate(.5f, .5f, .5f);
            pose.mulPose(Axis.ZP.rotationDegrees(180));
            pose.translate(0, -.5f, 0);
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(ReconBirdRenderer.TEXTURE)),
                    light, overlay);
            AvianPlating.draw(model,pose,buffers,light,1,12);
        } finally {
            pose.popPose();
        }
    }
}
