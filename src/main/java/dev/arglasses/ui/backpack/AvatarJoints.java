package dev.arglasses.ui.backpack;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.arglasses.ui.backpack.EquipmentRig.Joint;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

/**
 * 玩家绘制层 --> 人物关节姿态 --> 屏幕坐标 --> 装备连线
 * 只抓取当前预览玩家的一次绘制，不缓存玩家对象或渲染器。
 */
public final class AvatarJoints {
    private static final Joint[] JOINTS = Joint.values();
    private static AvatarJoints current;
    private static Player actor;
    private final Vector3f[] points = new Vector3f[JOINTS.length];
    private final Vector3f first = new Vector3f();
    private final Vector3f second = new Vector3f();
    private int sampled;

    public static boolean capturing(Player player) { return current != null && actor == player; }

    public AvatarJoints() {
        for (var joint : JOINTS) {
            points[joint.ordinal()] = new Vector3f();
        }
    }

    public void capture(Player player, Runnable draw) {
        var previous = current;
        var previousActor = actor;
        current = this;
        actor = player;
        sampled = 0;
        try {
            draw.run();
        } finally {
            current = previous;
            actor = previousActor;
        }
    }

    public static void sample(PoseStack pose, PlayerModel<AbstractClientPlayer> model, AbstractClientPlayer player) {
        var target = current;
        if (target == null || player != actor || target.sampled != 0) return;
        HumanoidArm primary=player.getMainArm();
        target.project(pose,model.head,Joint.HELMET,0,-.43f,0);
        target.project(pose,model.head,Joint.GLASSES,0,-.26f,-.255f);
        target.project(pose,model.body,Joint.CHEST,0,.245f,-.13f);
        target.between(pose,model.leftLeg,model.rightLeg,Joint.LEGS,.11f,-.10f);
        target.between(pose,model.leftLeg,model.rightLeg,Joint.FEET,.68f,-.025f);
        target.grip(pose,model,primary,Joint.MAIN_HAND);
        target.grip(pose,model,primary.getOpposite(),Joint.HAND);
    }

    private void project(PoseStack pose,ModelPart part,Joint joint,float x,float y,float z){
        readPart(pose,part,x,y,z,points[joint.ordinal()]);
        if(points[joint.ordinal()].isFinite()) sampled|=1<<joint.ordinal();
    }

    private void between(PoseStack pose,ModelPart a,ModelPart b,Joint joint,float y,float z) {
        readPart(pose,a,0,y,z,first);
        readPart(pose,b,0,y,z,second);
        points[joint.ordinal()].set(first).lerp(second,.5f);
        if(points[joint.ordinal()].isFinite())sampled|=1<<joint.ordinal();
    }

    private static void readPart(PoseStack pose,ModelPart part,float x,float y,float z,Vector3f result){
        pose.pushPose();
        try {
            part.translateAndRotate(pose);
            pose.last().pose().transformPosition(x,y,z,result);
        } finally {pose.popPose();}
    }

    /** 复用原版 ItemInHandLayer 的手臂变换与握点，包括细手臂偏移。 */
    private void grip(PoseStack pose, PlayerModel<AbstractClientPlayer> model, HumanoidArm arm, Joint joint) {
        pose.pushPose();
        try {
            model.translateToHand(arm,pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            pose.mulPose(Axis.YP.rotationDegrees(180));
            samplePoint(pose,joint,arm==HumanoidArm.LEFT?-.0625f:.0625f,.125f,-.625f);
        }finally{pose.popPose();}
    }

    public static void sampleYsm(PoseStack pose, Player player, Joint joint, float x, float y, float z) {
        if (capturing(player)) current.samplePoint(pose, joint, x, y, z);
    }

    public static void sampleYsmBody(PoseStack pose, Player player) {
        if (!capturing(player)) return;
        float height = player.getBbHeight();
        if (!Float.isFinite(height) || height <= 0) return;
        // 这些点留在本次 YSM 身体矩阵内，继承模型的整体转动和比例。
        current.samplePoint(pose, Joint.CHEST, -.13f, height * .70f, -.12f);
        current.samplePoint(pose, Joint.LEGS, -.10f, height * .36f, -.08f);
        current.samplePoint(pose, Joint.FEET, .14f, height * .10f, -.08f);
    }

    private void samplePoint(PoseStack pose, Joint joint, float x, float y, float z) {
        var p = pose.last().pose().transformPosition(x, y, z, points[joint.ordinal()]);
        if (p.isFinite()) sampled |= 1 << joint.ordinal();
    }

    /** 缺失关节隐藏对应线条。有效端点不会被软件夹到人物预览框边缘。 */
    public Vector3f point(Joint joint) {
        int id=joint.ordinal();
        return (sampled&(1<<id))!=0?points[id]:null;
    }
}
