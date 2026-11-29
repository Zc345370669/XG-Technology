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

    @SubscribeEvent public static void extensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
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

    @Override public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack pose,
                                       MultiBufferSource buffers, int light, int overlay) {
        if (model == null) {
            model = new ReconBirdModel(Minecraft.getInstance().getEntityModels().bakeLayer(ReconBirdModel.LAYER));
            model.foldForItem();
        }
        pose.pushPose();
        try {
            // 原版自定义物品坐标原点是方块下角；原模型 Y 轴朝下、面向 -Z。
            pose.translate(.5f, .5f, .5f);
            pose.mulPose(Axis.ZP.rotationDegrees(180));
            pose.translate(0, -.5f, 0);
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(ReconBirdRenderer.TEXTURE)),
                    light, overlay);
            model.renderOptics(pose, buffers.getBuffer(RenderType.eyes(ReconBirdRenderer.TEXTURE)), overlay);
        } finally {
            pose.popPose();
        }
    }
}
