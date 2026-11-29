/*
 * AR Recon Bird | 统一模块化架构与中文说明 | v0.10.4
 * 文件: com/arreconbird/client/BirdAnimationController.java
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
 * 职责：客户端动画控制
 * 开发者修改指南：仅负责姿态表现；不能在这里修改服务端飞行状态。
 * 所属范围：client；详见项目根目录 ARCHITECTURE.md。
 * 此注释是开发规范，不代表尚未实现的模块已经完成。
 */

package dev.arglasses.reconbird.client;

import dev.arglasses.reconbird.entity.ReconBirdEntity;
import dev.arglasses.reconbird.module.flight.FlightState;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import java.util.WeakHashMap;
import java.util.Map;

/**
 * Client-side procedural animation baseline. Does not claim to play the original
 * Blockbench clips. Flight state is inferred from synced entity movement only.
 * Never modifies the world or server-authoritative entity movement.
 */
public final class BirdAnimationController {
    // 渲染器可能共享 Model 实例：每只机械鸟独立保存动画状态，弱引用防止实体卸载后泄漏。
    private final Map<ReconBirdEntity, Transition> transitions = new WeakHashMap<>();
    private static final float TRANSITION_SECONDS = 0.22F;
    private static final class Transition {
        FlightState current;
        FlightState previous;
        float started;
        float previousStarted;
        Transition(FlightState state, float ticks) { current = state; started = ticks; }
    }
    private final ModelPart root;
    private final ModelPart body, head, leftShoulder, rightShoulder;
    private final ModelPart leftElbow, rightElbow, leftTip, rightTip;
    private final ModelPart tail, tailFan, leftFoot, rightFoot;

    public BirdAnimationController(ModelPart root) {
        this.root = root;
        body = root.getChild("body_root");
        head = body.getChild("neck").getChild("head");
        leftShoulder = body.getChild("left_wing_shoulder");
        rightShoulder = body.getChild("right_wing_shoulder");
        leftElbow = leftShoulder.getChild("left_wing_elbow");
        rightElbow = rightShoulder.getChild("right_wing_elbow");
        leftTip = leftElbow.getChild("left_wing_tip");
        rightTip = rightElbow.getChild("right_wing_tip");
        tail = body.getChild("tail_root");
        tailFan = tail.getChild("tail_fan");
        leftFoot = body.getChild("left_leg_hip").getChild("left_foot");
        rightFoot = body.getChild("right_leg_hip").getChild("right_foot");
    }

    public void apply(ReconBirdEntity bird, float ticks, float yawDegrees, float pitchDegrees) {
        // 优先使用服务器同步的状态；动画绝不反向控制飞行物理。
        final FlightState state = bird.getVisualFlightState();
        final boolean airborne = state == FlightState.TAKING_OFF
                || state == FlightState.FLYING || state == FlightState.GLIDING
                || state == FlightState.HOVERING || state == FlightState.LANDING;
        final double velocity = bird.getDeltaMovement().horizontalDistanceSqr();
        final float rate = state == FlightState.HOVERING ? 0.85F
                : state == FlightState.TAKING_OFF ? 0.95F
                : state == FlightState.GLIDING ? 0.12F
                : state == FlightState.LANDING ? 0.35F : 0.65F;
        // 飞行速度越高，振翅节奏略快；滑翔仍以展开双翼为主。
        final float speedFactor = Mth.clamp((float)Math.sqrt(velocity) * 1.3F, 0.75F, 1.5F);
        final float phase = ticks * (airborne ? rate * speedFactor : 0.09F);
        final float flap = Mth.sin(phase);
        final float flapScale = state == FlightState.GLIDING ? 0.12F
                : state == FlightState.HOVERING ? 0.8F
                : state == FlightState.LANDING ? 0.4F : 1.0F;
        head.yRot = Mth.clamp(yawDegrees * Mth.DEG_TO_RAD, -0.75F, 0.75F);
        head.xRot = Mth.clamp(pitchDegrees * Mth.DEG_TO_RAD, -0.5F, 0.5F);
        if (airborne) {
            // Flight pose with mirrored wing articulation and secondary feather lag.
            leftShoulder.zRot = -0.28F - 0.48F * flap * flapScale;
            rightShoulder.zRot = 0.28F + 0.48F * flap * flapScale;
            leftElbow.zRot = -0.20F - 0.15F * flapScale * Mth.sin(phase - 0.5F);
            rightElbow.zRot = 0.20F + 0.15F * flapScale * Mth.sin(phase - 0.5F);
            leftTip.zRot = -0.12F - 0.13F * flapScale * Mth.sin(phase - 0.9F);
            rightTip.zRot = 0.12F + 0.13F * flapScale * Mth.sin(phase - 0.9F);
            body.xRot = Mth.clamp((float)(-bird.getDeltaMovement().y * 0.55 + velocity * 0.18), -0.18F, 0.22F);
            leftFoot.xRot = 0.32F;
            rightFoot.xRot = 0.32F;
        } else {
            // Folded resting wings, subtle idle scan, stable feet.
            leftShoulder.zRot = -0.09F;
            rightShoulder.zRot = 0.09F;
            leftElbow.zRot = -0.15F;
            rightElbow.zRot = 0.15F;
            leftTip.zRot = -0.12F;
            rightTip.zRot = 0.12F;
            head.yRot += 0.07F * Mth.sin(ticks * 0.045F);
        }
        tail.xRot = 0.07F * Mth.sin(phase * 0.6F);
        tailFan.yRot = 0.08F * Mth.sin(phase * 0.4F);
        // 使用 Blockbench 原始旋转关键帧覆盖相应骨骼；没有轨道的骨骼保留程序化姿态。
        // 绝不从客户端动画写回实体的物理位置或飞行状态。
        String clip = clipName(state);
        Transition transition = transitions.computeIfAbsent(bird, b -> new Transition(state, ticks));
        if (transition.current != state || ticks < transition.started) {
            transition.previous = transition.current;
            transition.previousStarted = transition.started;
            transition.current = state;
            transition.started = ticks;
        }
        float elapsed = Math.max(0.0F, (ticks - transition.started) / 20.0F);
        float blend = Mth.clamp(elapsed / TRANSITION_SECONDS, 0.0F, 1.0F);
        // 先采样旧姿态，再按过渡权重采样新姿态；每只实体使用自己的动画时间轴。
        if (transition.previous != null && blend < 1.0F) {
            BlockbenchClipPlayer.apply(clipName(transition.previous), root,
                    Math.max(0.0F, (ticks - transition.previousStarted) / 20.0F), 1.0F);
        } else {
            transition.previous = null;
        }
        BlockbenchClipPlayer.apply(clip, root, elapsed, blend);
        // 翼尖次级动态只补充未被主动画控制的轴，保持左右镜像。
        if (airborne) {
            leftTip.yRot += 0.06F * Mth.sin(phase - 0.85F);
            rightTip.yRot -= 0.06F * Mth.sin(phase - 0.85F);
        }
    }
    private static String clipName(FlightState state) {
        return switch (state) {
            case GROUNDED -> "idle_scan";
            case TAKING_OFF -> "takeoff";
            case FLYING -> "wing_flap";
            case GLIDING -> "flight_glide";
            case HOVERING -> "hover";
            case LANDING -> "landing";
            case PERCHED -> "shoulder_perch";
        };
    }

}
