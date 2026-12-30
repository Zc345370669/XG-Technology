package dev.arglasses.equipment;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

public final class GlassesRenderLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    /** 客户端按玩家隔离，不强持有离开世界的玩家。初次跟踪不重播历史佩戴动作。 */
    private static final java.util.WeakHashMap<AbstractClientPlayer,Motion> motions=new java.util.WeakHashMap<>();
    public static Motion motion(AbstractClientPlayer p){
        var state=motions.computeIfAbsent(p,k->new Motion());
        state.update(p);
        return state;
    }
    public static final class Motion {
        private ItemStack worn,old=ItemStack.EMPTY;
        private long start;
        private int slot;
        private float lift,blend;
        public float lift(){return lift;}
        public float blend(){return blend;}
        ItemStack shown(){return worn.isEmpty()?old:worn;}
        private static float ramp(float v){float u=Math.clamp(v,0f,1f);return u*u*(3-2*u);}
        private void update(AbstractClientPlayer p){
            var live=dev.arglasses.compat.YsmBridge.renderStack(p);
            long now=net.minecraft.Util.getMillis();
            if(worn!=null&&worn.isEmpty()!=live.isEmpty()){
                old=worn;start=now;slot=p.getInventory().selected;
            }
            if(worn==null||!ItemStack.matches(worn,live))worn=live.copy();
            boolean putting=!worn.isEmpty();
            float phase=(now-start)/(putting?1570f:1080f);
            if(start==0||phase>=1||!p.isAlive()||p.swinging||p.isUsingItem()||slot!=p.getInventory().selected){
                old=ItemStack.EMPTY;start=0;lift=blend=0;return;
            }
            blend=ramp(phase/.22f)*(1-ramp((phase-.64f)/.35f));
            lift=putting?1-ramp((phase-.12f)/.44f):ramp((phase-.24f)/.58f);
        }
    }
    private static final float HEAD_XY_SCALE = 0.59f;
    private static final float HEAD_DEPTH_SCALE = 1.18f;
    private static final double HEAD_Y = -0.225;
    private static final double HEAD_Z = -0.055;

    public GlassesRenderLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                       float limbSwing, float limbAmount, float partial, float age, float yaw, float pitch) {
        // 预览连线取本次模型绘制的实体姿态，平常世界渲染没有采样成本。
        dev.arglasses.ui.backpack.AvatarJoints.sample(pose, getParentModel(), player);
        var movement=motion(player);
        ItemStack stack=movement.shown();
        if (player.isInvisible() || Equipment.kind(stack) == null || !getParentModel().head.visible) return;
        pose.pushPose();
        try {
            getParentModel().head.translateAndRotate(pose);
            float lift=movement.lift();
            float arc=(float)Math.sin(lift*Math.PI);
            pose.translate(.056*lift,.54*lift,-.42*lift-.13*arc);
            pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(6*arc));
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(31*lift-9*arc));
            pose.translate(0, HEAD_Y, HEAD_Z);
            pose.scale(HEAD_XY_SCALE, -HEAD_XY_SCALE, HEAD_DEPTH_SCALE);
            dev.arglasses.compat.YsmBridge.calibrateVanilla(pose, player, stack);
            drawItem(pose, buffers, light, player, stack);
        } finally {
            pose.popPose();
        }
    }

    public static void drawItem(PoseStack pose, MultiBufferSource buffers, int light,
                                net.minecraft.world.entity.player.Player player, ItemStack stack) {
        pose.pushPose();
        try {
            if (Equipment.kind(stack) == GlassesKind.LEFT) {
                // 单片镜沿用已验证的佩戴位置。换算为共用的头戴坐标，
                // 让原版玩家和 YSM 头骨入口使用相同的单片镜校正。
                pose.translate(0, (-0.265 - HEAD_Y) / -HEAD_XY_SCALE, (-0.272 - HEAD_Z) / HEAD_DEPTH_SCALE);
                pose.scale(-0.52f / HEAD_XY_SCALE, 0.52f / HEAD_XY_SCALE, 0.52f / HEAD_DEPTH_SCALE);
            }
            Minecraft.getInstance().getItemRenderer().renderStatic(stack, ItemDisplayContext.HEAD,
                    light, OverlayTexture.NO_OVERLAY, pose, buffers, player.level(), player.getId());
        } finally {
            pose.popPose();
        }
    }
}
