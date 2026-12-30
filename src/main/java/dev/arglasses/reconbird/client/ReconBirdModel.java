/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/client/ReconBirdModel.java
 *
 * 【架构原则】
 * 1. 核心实体保持轻量：功能通过 BirdModule / BirdModuleManager 注册与调度。
 * 2. 单一职责、低耦合：飞行、导航、侦察、摄像、动画、存储、升级各自独立。
 * 3. 服务端权威：实体状态、权限、物品与指令在服务端校验；客户端只负责表现。
 * 4. 持久化与同步分离：持久数据使用模块化 NBT；网络数据需单独定义并验证。
 * 5. 可选兼容：ARGlasses / Superb Warfare / Doggie's New Vehicle 不得成为核心硬依赖。
 * 6. 资源与逻辑分离：Blockbench 模型、材质、动画独立维护，不在业务类中硬编码。
 * 7. 安全降级：未安装兼容模组、缺少接口或模块失败时，不伪造功能执行结果。
 * 8. 保留已有功能和旧存档迁移；禁止未经验证声称编译或实机通过。
 *
 * 【整体架构（统一目标结构）】
 * 入口 ARReconBird / registry / config
 *   ↓
 * 核心 entity + BirdModule + BirdModuleManager + ModuleRegistry
 *   ├─ ownership：主人、实体身份与权限
 *   ├─ flight / navigation：飞行、避障、巡逻、返航
 *   ├─ camera / recon：真实摄像数据、侦察与目标记录
 *   ├─ projection：机械眼投影原点、姿态、数据输出
 *   ├─ storage / interaction / upgrade：存储、交互、升级
 *   ├─ client/model/renderer/animation：仅客户端模型与动画
 *   └─ api / network / config：跨模块接口、同步、配置
 *   ↓
 * compat（可选适配）：ARGlasses / Superb Warfare /
 * Doggie's New Vehicle / CustomHUD / PhoneCore
 *
 * 【跨模组边界】
 * AR Recon Bird：真实机械鸟实体、飞行、侦察、摄像状态、投影数据。
 * ARGlasses：全息 HUD、三维投影渲染、RTS 沙盒、弹道预测与指挥交互。
 * 载具与火炮：由对应模组执行真实操作；未验证接口时只能展示/模拟。
 *
 * 【模块生命周期】
 * 创建实体 → 注册模块 → 加载 NBT → 服务端 Tick → 保存 NBT → 卸载。
 * 客户端动画与渲染独立；网络指令必须经过服务端校验。
 * 以上为统一目标架构；目录或功能尚未实现不表示已经完成。
 *
 * 【本文件职责】
 * 职责：模型骨骼结构
 * 开发者修改指南：修改骨骼名称时同步检查 Blockbench 与动画控制器。
 * 所属范围：client；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.resources.ResourceLocation;

/** Generated geometry from v0.6 Blockbench cuboids. Original Blockbench rotation clips are applied by BirdAnimationController. */
public final class ReconBirdModel extends HierarchicalModel<ReconBirdEntity> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(dev.arglasses.ARGlasses.ID, "recon_bird"), "main");
    private final ModelPart root;
    private final java.util.List<ModelPart> parts;
    private final BirdAnimationController animation;
    private final ModelPart body, neck, head, lens, lensSurface;
    public ReconBirdModel(ModelPart root) {
        this.root = root;
        this.parts = root.getAllParts().toList();
        this.animation = new BirdAnimationController(root);
        body = root.getChild("body_root");
        neck = body.getChild("neck");
        head = neck.getChild("head");
        lens = head.getChild("camera_primary");
        lensSurface = head.getChild("cube_9");
    }
    @Override public ModelPart root() { return root; }
    @Override public void setupAnim(ReconBirdEntity bird, float limbSwing, float limbSwingAmount, float ageInTicks, float netHeadYaw, float headPitch) {
        parts.forEach(ModelPart::resetPose);
        animation.apply(bird, ageInTicks, netHeadYaw, headPitch);
        // 姿态使用实际插值前的位移，不把滚转写回服务器航向。
        var v=bird.position().subtract(bird.xo,bird.yo,bird.zo);
        var front=net.minecraft.world.phys.Vec3.directionFromRotation(0,bird.getYRot());
        float fold=bird.fold(ageInTicks-bird.tickCount);
        body.zRot+=Math.clamp((float)(v.x*front.z-v.z*front.x)*.58f,-.3f,.3f)*(1-fold);
        body.xRot+=Math.clamp((float)(v.dot(front)*.28-v.y*.4),-.18f,.18f)*(1-fold);
        if(fold>0)foldWing(fold);
    }
    private void foldWing(float fold){
        // 翼尖先收入，肘部随后，尾翼避开肩关节扫过的空间。
        float elbow=Math.clamp((fold-.07f)*1.55f,0,1);
        float tipLock=Math.min(1,fold*2.7f);
        float tailLock=Math.clamp((fold-.16f)/.84f,0,1);
        for(int i=-1;i<=1;i+=2){
            String side=i<0?"left_wing_":"right_wing_";
            var shoulder=body.getChild(side+"shoulder");
            shoulder.yRot+=(i*-.98f-shoulder.yRot)*fold;
            shoulder.zRot*=1-fold;
            var joint=shoulder.getChild(side+"elbow");
            joint.yRot+=(i*1.86f-joint.yRot)*elbow;
            joint.getChild(side+"tip").yRot=-i*1.17f*tipLock;
        }
        body.getChild("tail_root").xRot-=.55f*tailLock;
        neck.xRot+=.28f*fold;
    }
    /** 镜头专用骨架回到静止姿势，保留模型原生光轴和镜面净空。 */
    public void neutralOptics() {
        root.resetPose();
        body.resetPose();
        neck.resetPose();
        head.resetPose();
        lens.resetPose();
    }

    /** 中线成像器与 AvianPlating 共用头部局部坐标。像素转世界格，俯仰绕颈部末端。 */
    public void pilotAxis(com.mojang.blaze3d.vertex.PoseStack pose,float pitch){
        root.translateAndRotate(pose);
        body.translateAndRotate(pose);
        neck.translateAndRotate(pose);
        head.translateAndRotate(pose);
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(pitch));
        pose.translate(0,-2.57/16,-5.65/16);
    }

    /** 主摄像头使用 Blockbench 标记，沿原光轴向前移一个小的镜面净空。 */
    public void opticalAxis(com.mojang.blaze3d.vertex.PoseStack pose) {
        root.translateAndRotate(pose);
        body.translateAndRotate(pose);
        neck.translateAndRotate(pose);
        head.translateAndRotate(pose);
        lens.translateAndRotate(pose);
        pose.translate(0, 0, -0.055f);
    }

    /** 物品使用独立骨骼缓存，收翼姿态不影响同屏的实体动画。 */
    public void foldForItem(float folded) {
        parts.forEach(ModelPart::resetPose);
        BlockbenchClipPlayer.apply("shoulder_perch", root, 0, 1);
        head.yRot = head.xRot = 0;
        foldWing(folded);
    }

    /** 只让几何中原有的蓝色光学组件发光。 */
    public void renderOptics(com.mojang.blaze3d.vertex.PoseStack pose, com.mojang.blaze3d.vertex.VertexConsumer vertices,
                             int overlay) {
        pose.pushPose();
        try {
            root.translateAndRotate(pose);
            body.translateAndRotate(pose);
            neck.translateAndRotate(pose);
            head.translateAndRotate(pose);
            lensSurface.render(pose, vertices, 0xf000f0, overlay);
        } finally {
            pose.popPose();
        }
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition p0 = root.addOrReplaceChild("body_root", CubeListBuilder.create(), PartPose.offset(0.000F, 12.000F, 0.000F));
        p0.addOrReplaceChild("cube_0", CubeListBuilder.create().texOffs(0, 0).addBox(-4.000F, -5.000F, -3.000F, 8.000F, 8.000F, 7.000F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_1", CubeListBuilder.create().texOffs(0, 0).addBox(-3.500F, -4.000F, 3.000F, 7.000F, 4.000F, 2.000F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_2", CubeListBuilder.create().texOffs(0, 0).addBox(-3.000F, 0.000F, 0.000F, 6.000F, 5.000F, 5.000F), PartPose.ZERO);
        PartDefinition p1 = p0.addOrReplaceChild("neck", CubeListBuilder.create(), PartPose.offset(0.000F, -4.000F, -2.000F));
        p1.addOrReplaceChild("cube_3", CubeListBuilder.create().texOffs(0, 0).addBox(-2.000F, -3.000F, -2.000F, 4.000F, 4.000F, 3.000F), PartPose.ZERO);
        PartDefinition p2 = p1.addOrReplaceChild("head", CubeListBuilder.create(), PartPose.offset(0.000F, -3.000F, -1.000F));
        p2.addOrReplaceChild("cube_4", CubeListBuilder.create().texOffs(0, 0).addBox(-3.000F, -4.000F, -4.000F, 6.000F, 5.000F, 5.000F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_5", CubeListBuilder.create().texOffs(0, 0).addBox(-1.500F, -1.000F, -7.000F, 3.000F, 2.000F, 3.000F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_6", CubeListBuilder.create().texOffs(0, 0).addBox(-0.800F, 0.000F, -8.000F, 1.600F, 2.000F, 2.000F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_7", CubeListBuilder.create().texOffs(0, 0).addBox(-3.400F, -2.000F, -3.000F, 0.500F, 2.000F, 2.000F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_8", CubeListBuilder.create().texOffs(0, 0).addBox(2.900F, -2.000F, -3.000F, 0.500F, 2.000F, 2.000F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_9", CubeListBuilder.create().texOffs(0, 0).addBox(-3.800F, -1.800F, -3.600F, 0.500F, 1.600F, 1.600F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_10", CubeListBuilder.create().texOffs(0, 0).addBox(-0.400F, -6.000F, -1.000F, 0.800F, 2.000F, 1.000F), PartPose.ZERO);
        PartDefinition p3 = p2.addOrReplaceChild("camera_left_eye", CubeListBuilder.create(), PartPose.offset(-3.550F, -1.000F, -3.700F));
        PartDefinition p4 = p2.addOrReplaceChild("hologram_projector_origin", CubeListBuilder.create(), PartPose.offset(-3.550F, -1.000F, -4.000F));
        PartDefinition p5 = p2.addOrReplaceChild("camera_right_eye", CubeListBuilder.create(), PartPose.offset(3.550F, -1.000F, -3.500F));
        p2.addOrReplaceChild("cube_11", CubeListBuilder.create().texOffs(0, 0).addBox(-3.600F, -2.400F, -3.700F, 0.900F, 2.700F, 2.800F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_12", CubeListBuilder.create().texOffs(0, 0).addBox(2.700F, -2.400F, -3.700F, 0.900F, 2.700F, 2.800F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_13", CubeListBuilder.create().texOffs(0, 0).addBox(-2.300F, -4.300F, -3.800F, 4.600F, 1.300F, 3.700F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_14", CubeListBuilder.create().texOffs(0, 0).addBox(-4.050F, -2.000F, -3.900F, 0.550F, 2.000F, 0.700F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_15", CubeListBuilder.create().texOffs(0, 0).addBox(-0.550F, 0.600F, -8.400F, 1.100F, 1.100F, 1.800F), PartPose.ZERO);
        PartDefinition p6 = p2.addOrReplaceChild("projector_shutter", CubeListBuilder.create(), PartPose.offset(-3.550F, -1.000F, -4.000F));
        p6.addOrReplaceChild("cube_16", CubeListBuilder.create().texOffs(0, 0).addBox(-1.000F, -1.050F, -0.650F, 2.000F, 0.250F, 0.400F), PartPose.ZERO);
        p6.addOrReplaceChild("cube_17", CubeListBuilder.create().texOffs(0, 0).addBox(-1.000F, 0.700F, -0.650F, 2.000F, 0.250F, 0.400F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_18", CubeListBuilder.create().texOffs(0, 0).addBox(-4.700F, -1.800F, -4.500F, 0.300F, 1.500F, 0.350F), PartPose.ZERO);
        p2.addOrReplaceChild("cube_19", CubeListBuilder.create().texOffs(0, 0).addBox(-2.700F, -1.800F, -4.500F, 0.300F, 1.500F, 0.350F), PartPose.ZERO);
        PartDefinition p7 = p2.addOrReplaceChild("camera_primary", CubeListBuilder.create(), PartPose.offset(-3.550F, -1.000F, -4.250F));
        PartDefinition p8 = p2.addOrReplaceChild("beak_tip", CubeListBuilder.create(), PartPose.offset(0.000F, 0.000F, -5.500F));
        p1.addOrReplaceChild("cube_20", CubeListBuilder.create().texOffs(0, 0).addBox(-2.400F, -2.200F, -2.300F, 4.800F, 2.200F, 0.700F), PartPose.ZERO);
        PartDefinition p9 = p0.addOrReplaceChild("left_wing_shoulder", CubeListBuilder.create(), PartPose.offset(-4.000F, -3.000F, 0.000F));
        p9.addOrReplaceChild("cube_21", CubeListBuilder.create().texOffs(0, 0).addBox(-4.000F, -1.000F, -1.000F, 4.000F, 3.000F, 4.000F), PartPose.ZERO);
        PartDefinition p10 = p9.addOrReplaceChild("left_wing_elbow", CubeListBuilder.create(), PartPose.offset(-4.000F, 1.000F, 1.000F));
        p10.addOrReplaceChild("cube_22", CubeListBuilder.create().texOffs(0, 0).addBox(-5.000F, -1.000F, -1.000F, 5.000F, 3.000F, 3.000F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_23", CubeListBuilder.create().texOffs(0, 0).addBox(-3.000F, 1.000F, 1.000F, 3.000F, 2.000F, 5.000F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_24", CubeListBuilder.create().texOffs(0, 0).addBox(-4.100F, 1.500F, 1.000F, 3.200F, 2.000F, 5.800F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_25", CubeListBuilder.create().texOffs(0, 0).addBox(-5.200F, 2.000F, 1.000F, 3.400F, 2.000F, 6.600F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_26", CubeListBuilder.create().texOffs(0, 0).addBox(-6.300F, 2.500F, 1.000F, 3.600F, 2.000F, 7.400F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_27", CubeListBuilder.create().texOffs(0, 0).addBox(-4.700F, -1.400F, -1.400F, 4.300F, 0.800F, 2.900F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_28", CubeListBuilder.create().texOffs(0, 0).addBox(-4.000F, -1.800F, -0.200F, 3.000F, 0.300F, 0.600F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_29", CubeListBuilder.create().texOffs(0, 0).addBox(-2.100F, 2.700F, 3.300F, 1.500F, 0.600F, 2.900F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_30", CubeListBuilder.create().texOffs(0, 0).addBox(-2.980F, 3.120F, 3.950F, 1.510F, 0.600F, 3.000F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_31", CubeListBuilder.create().texOffs(0, 0).addBox(-3.860F, 3.540F, 4.600F, 1.520F, 0.600F, 3.100F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_32", CubeListBuilder.create().texOffs(0, 0).addBox(-4.740F, 3.960F, 5.250F, 1.530F, 0.600F, 3.200F), PartPose.ZERO);
        p10.addOrReplaceChild("cube_33", CubeListBuilder.create().texOffs(0, 0).addBox(-5.620F, 4.380F, 5.900F, 1.540F, 0.600F, 3.300F), PartPose.ZERO);
        PartDefinition p11 = p10.addOrReplaceChild("left_wing_tip", CubeListBuilder.create(), PartPose.offset(-5.000F, 1.000F, 1.000F));
        p11.addOrReplaceChild("cube_34", CubeListBuilder.create().texOffs(0, 0).addBox(0.000F, 0.200F, -0.800F, 1.000F, 0.600F, 3.400F), PartPose.ZERO);
        p11.addOrReplaceChild("cube_35", CubeListBuilder.create().texOffs(0, 0).addBox(-1.300F, 0.550F, 0.100F, 1.000F, 0.600F, 3.400F), PartPose.ZERO);
        p11.addOrReplaceChild("cube_36", CubeListBuilder.create().texOffs(0, 0).addBox(-2.600F, 0.900F, 1.000F, 1.000F, 0.600F, 3.400F), PartPose.ZERO);
        p9.addOrReplaceChild("cube_37", CubeListBuilder.create().texOffs(0, 0).addBox(-3.600F, -1.300F, -1.400F, 3.400F, 0.800F, 3.800F), PartPose.ZERO);
        p9.addOrReplaceChild("cube_38", CubeListBuilder.create().texOffs(0, 0).addBox(-4.600F, -0.400F, -0.200F, 1.500F, 2.000F, 2.400F), PartPose.ZERO);
        PartDefinition p12 = p0.addOrReplaceChild("left_leg_hip", CubeListBuilder.create(), PartPose.offset(-2.000F, 3.000F, 2.000F));
        p12.addOrReplaceChild("cube_39", CubeListBuilder.create().texOffs(0, 0).addBox(-0.700F, 0.000F, -1.000F, 1.400F, 5.000F, 2.000F), PartPose.ZERO);
        PartDefinition p13 = p12.addOrReplaceChild("left_foot", CubeListBuilder.create(), PartPose.offset(0.000F, 5.000F, 0.000F));
        p13.addOrReplaceChild("cube_40", CubeListBuilder.create().texOffs(0, 0).addBox(-1.150F, -0.500F, -3.000F, 0.700F, 1.500F, 4.000F), PartPose.ZERO);
        p13.addOrReplaceChild("cube_41", CubeListBuilder.create().texOffs(0, 0).addBox(-0.350F, -0.500F, -3.000F, 0.700F, 1.500F, 4.000F), PartPose.ZERO);
        p13.addOrReplaceChild("cube_42", CubeListBuilder.create().texOffs(0, 0).addBox(0.450F, -0.500F, -3.000F, 0.700F, 1.500F, 4.000F), PartPose.ZERO);
        p12.addOrReplaceChild("cube_43", CubeListBuilder.create().texOffs(0, 0).addBox(-0.600F, 3.000F, -1.600F, 1.200F, 1.700F, 2.900F), PartPose.ZERO);
        PartDefinition p14 = p0.addOrReplaceChild("right_wing_shoulder", CubeListBuilder.create(), PartPose.offset(4.000F, -3.000F, 0.000F));
        p14.addOrReplaceChild("cube_44", CubeListBuilder.create().texOffs(0, 0).addBox(0.000F, -1.000F, -1.000F, 4.000F, 3.000F, 4.000F), PartPose.ZERO);
        PartDefinition p15 = p14.addOrReplaceChild("right_wing_elbow", CubeListBuilder.create(), PartPose.offset(4.000F, 1.000F, 1.000F));
        p15.addOrReplaceChild("cube_45", CubeListBuilder.create().texOffs(0, 0).addBox(0.000F, -1.000F, -1.000F, 5.000F, 3.000F, 3.000F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_46", CubeListBuilder.create().texOffs(0, 0).addBox(0.000F, 1.000F, 1.000F, 3.000F, 2.000F, 5.000F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_47", CubeListBuilder.create().texOffs(0, 0).addBox(0.900F, 1.500F, 1.000F, 3.200F, 2.000F, 5.800F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_48", CubeListBuilder.create().texOffs(0, 0).addBox(1.800F, 2.000F, 1.000F, 3.400F, 2.000F, 6.600F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_49", CubeListBuilder.create().texOffs(0, 0).addBox(2.700F, 2.500F, 1.000F, 3.600F, 2.000F, 7.400F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_50", CubeListBuilder.create().texOffs(0, 0).addBox(0.400F, -1.400F, -1.400F, 4.300F, 0.800F, 2.900F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_51", CubeListBuilder.create().texOffs(0, 0).addBox(1.000F, -1.800F, -0.200F, 3.000F, 0.300F, 0.600F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_52", CubeListBuilder.create().texOffs(0, 0).addBox(0.600F, 2.700F, 3.300F, 1.500F, 0.600F, 2.900F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_53", CubeListBuilder.create().texOffs(0, 0).addBox(1.470F, 3.120F, 3.950F, 1.510F, 0.600F, 3.000F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_54", CubeListBuilder.create().texOffs(0, 0).addBox(2.340F, 3.540F, 4.600F, 1.520F, 0.600F, 3.100F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_55", CubeListBuilder.create().texOffs(0, 0).addBox(3.210F, 3.960F, 5.250F, 1.530F, 0.600F, 3.200F), PartPose.ZERO);
        p15.addOrReplaceChild("cube_56", CubeListBuilder.create().texOffs(0, 0).addBox(4.080F, 4.380F, 5.900F, 1.540F, 0.600F, 3.300F), PartPose.ZERO);
        PartDefinition p16 = p15.addOrReplaceChild("right_wing_tip", CubeListBuilder.create(), PartPose.offset(5.000F, 1.000F, 1.000F));
        p16.addOrReplaceChild("cube_57", CubeListBuilder.create().texOffs(0, 0).addBox(-1.000F, 0.200F, -0.800F, 1.000F, 0.600F, 3.400F), PartPose.ZERO);
        p16.addOrReplaceChild("cube_58", CubeListBuilder.create().texOffs(0, 0).addBox(0.300F, 0.550F, 0.100F, 1.000F, 0.600F, 3.400F), PartPose.ZERO);
        p16.addOrReplaceChild("cube_59", CubeListBuilder.create().texOffs(0, 0).addBox(1.600F, 0.900F, 1.000F, 1.000F, 0.600F, 3.400F), PartPose.ZERO);
        p14.addOrReplaceChild("cube_60", CubeListBuilder.create().texOffs(0, 0).addBox(0.200F, -1.300F, -1.400F, 3.400F, 0.800F, 3.800F), PartPose.ZERO);
        p14.addOrReplaceChild("cube_61", CubeListBuilder.create().texOffs(0, 0).addBox(3.100F, -0.400F, -0.200F, 1.500F, 2.000F, 2.400F), PartPose.ZERO);
        PartDefinition p17 = p0.addOrReplaceChild("right_leg_hip", CubeListBuilder.create(), PartPose.offset(2.000F, 3.000F, 2.000F));
        p17.addOrReplaceChild("cube_62", CubeListBuilder.create().texOffs(0, 0).addBox(-0.700F, 0.000F, -1.000F, 1.400F, 5.000F, 2.000F), PartPose.ZERO);
        PartDefinition p18 = p17.addOrReplaceChild("right_foot", CubeListBuilder.create(), PartPose.offset(0.000F, 5.000F, 0.000F));
        p18.addOrReplaceChild("cube_63", CubeListBuilder.create().texOffs(0, 0).addBox(-1.150F, -0.500F, -3.000F, 0.700F, 1.500F, 4.000F), PartPose.ZERO);
        p18.addOrReplaceChild("cube_64", CubeListBuilder.create().texOffs(0, 0).addBox(-0.350F, -0.500F, -3.000F, 0.700F, 1.500F, 4.000F), PartPose.ZERO);
        p18.addOrReplaceChild("cube_65", CubeListBuilder.create().texOffs(0, 0).addBox(0.450F, -0.500F, -3.000F, 0.700F, 1.500F, 4.000F), PartPose.ZERO);
        p17.addOrReplaceChild("cube_66", CubeListBuilder.create().texOffs(0, 0).addBox(-0.600F, 3.000F, -1.600F, 1.200F, 1.700F, 2.900F), PartPose.ZERO);
        PartDefinition p19 = p0.addOrReplaceChild("tail_root", CubeListBuilder.create(), PartPose.offset(0.000F, 3.000F, 4.000F));
        p19.addOrReplaceChild("cube_67", CubeListBuilder.create().texOffs(0, 0).addBox(-2.900F, 0.000F, 0.000F, 1.000F, 2.000F, 6.800F), PartPose.ZERO);
        p19.addOrReplaceChild("cube_68", CubeListBuilder.create().texOffs(0, 0).addBox(-1.700F, 0.000F, 0.000F, 1.000F, 2.000F, 7.400F), PartPose.ZERO);
        p19.addOrReplaceChild("cube_69", CubeListBuilder.create().texOffs(0, 0).addBox(-0.500F, 0.000F, 0.000F, 1.000F, 2.000F, 8.000F), PartPose.ZERO);
        p19.addOrReplaceChild("cube_70", CubeListBuilder.create().texOffs(0, 0).addBox(0.700F, 0.000F, 0.000F, 1.000F, 2.000F, 7.400F), PartPose.ZERO);
        p19.addOrReplaceChild("cube_71", CubeListBuilder.create().texOffs(0, 0).addBox(1.900F, 0.000F, 0.000F, 1.000F, 2.000F, 6.800F), PartPose.ZERO);
        PartDefinition p20 = p19.addOrReplaceChild("tail_fan", CubeListBuilder.create(), PartPose.offset(0.000F, 0.000F, 3.000F));
        p20.addOrReplaceChild("cube_72", CubeListBuilder.create().texOffs(0, 0).addBox(-1.900F, 0.800F, 0.000F, 0.800F, 0.700F, 4.500F), PartPose.ZERO);
        p20.addOrReplaceChild("cube_73", CubeListBuilder.create().texOffs(0, 0).addBox(-0.400F, 0.800F, 0.000F, 0.800F, 0.700F, 4.500F), PartPose.ZERO);
        p20.addOrReplaceChild("cube_74", CubeListBuilder.create().texOffs(0, 0).addBox(1.100F, 0.800F, 0.000F, 0.800F, 0.700F, 4.500F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_75", CubeListBuilder.create().texOffs(0, 0).addBox(-0.550F, -4.000F, -3.550F, 1.100F, 7.000F, 0.500F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_76", CubeListBuilder.create().texOffs(0, 0).addBox(-3.800F, -4.000F, -3.600F, 2.800F, 5.000F, 0.500F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_77", CubeListBuilder.create().texOffs(0, 0).addBox(1.000F, -4.000F, -3.600F, 2.800F, 5.000F, 0.500F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_78", CubeListBuilder.create().texOffs(0, 0).addBox(-1.400F, -2.000F, 4.700F, 2.800F, 1.000F, 0.900F), PartPose.ZERO);
        p0.addOrReplaceChild("cube_79", CubeListBuilder.create().texOffs(0, 0).addBox(-1.100F, 0.000F, 4.700F, 2.200F, 1.000F, 0.800F), PartPose.ZERO);
        PartDefinition p21 = p0.addOrReplaceChild("perch_anchor", CubeListBuilder.create(), PartPose.offset(0.000F, 0.000F, 0.000F));
        return LayerDefinition.create(mesh, 128, 128);
    }
}
