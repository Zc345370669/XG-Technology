# 弹道物理与机械动力兼容

## 三种重力模式

| 模式 | 行为 |
| --- | --- |
| 自动识别 | 有可信物理提供方时采用其抛射物受力；否则沿用武器/原版参数 |
| 原版重力 | 完全忽略动态结构提供方，只使用原版/武器适配参数 |
| 机械动力学重力 | 必须存在可信提供方；没有可靠数据时隐藏预测，不用猜测值 |

入口：全息投影设置 → 物理页 → 「弹道重力模式」。

## 现有接口

- `PhysicsEnvironmentAdapter`：按弹丸提供重力/阻力修正。
- `MovingPlatformPhysics`：移动平台快照、局部坐标、线速度/角速度、继承策略。
- `CreatePlatform`：Create 6.0.x 移动结构反射适配。
- `ValkyrienPlatform`：VS 船厂炮口反射适配；Clockwork 可复用同一底层来源（未单独验证）。
- `BallisticPredictor`：统一解析环境受力，供提前量/弹着点/抛物线共用。

## 安全降级

- 未安装 Create/VS/Clockwork 时不增加前置依赖，启动不受影响。
- 反射类/方法缺失、API 异常、返回数据非有限时中止精确预测。
- 原版重力模式不会把结构重力套到普通抛射物。
- 不修改真实武器弹道或游戏物理，只影响全息显示。

## 验证状态

| 项目 | 状态 |
| --- | --- |
| 原版地面抛射物 | 继承历史验证；本阶段构建可编译 |
| 原版重力模式 | 纯规则检查覆盖；未完成实机轨迹对比 |
| 机械动力学重力模式 | 代码路径存在；当前环境未验证实际 Create/VS 实机 |
| 坐标转换/平台速度 | 继承阶段 38 的 `MovingPlatformPhysics`；本阶段未重跑动态结构实机 |
| 第三方枪械弹道 | TaCZ/卓越前线/DNV 适配继承；本阶段未重新实机 |

无法可靠计算时隐藏预测结果，而不是伪装适配成功。

## 已接入的独立弹丸物理

Endless Gravity 1.3.1（NeoForge 1.21.1）提供公开 `GravityApi.getGravityContext(Entity)`。XG 仅对末地、原版普通或光灵箭、已加载的干燥发射位置读取报告为 END 的重力偏移。该版本在箭 tick 末尾将偏移加到 Y 速度，XG 从原本向下的重力扣除该偏移，保留原版空气阻力。检测不到依赖、配置禁用和不适用的弹丸不会宣称受力变化。实测范围见 [TEST_REPORT.md](TEST_REPORT.md)。
 
尚未接入随高度变化的大气轨迹或 Create/Aeronautics/Sable、Valkyrien Skies、Clockwork 动态结构的世界坐标和炮弹受力。动态模式缺少可信数据时隐藏精确结果。来源 [Endless Gravity 1.3.1](https://modrinth.com/mod/endless-gravity/version/1oiNRddD)。
