# 第 25 阶段 · v0.19.6-alpha

唯一基线为上传的 ARGlasses_v0.19.5-alpha_Build_Verified_Complete(1).zip。原包 CRC 与原始源码重建通过。构建环境为 Minecraft 1.21.1、NeoForge 21.1.235、Java 21、Gradle 8.14.3、NeoGradle 7.1.38。Wrapper 版本、基线、最终干净编译、资源处理、测试及构建见 Validation 中的 01、02、09–12 日志。30 项 JavaExec 回归通过。NeoGradle 默认 testJunit 为 NO-SOURCE。

## 修改文件

| 文件 | 修改 |
| --- | --- |
| SuperbAimAmmoMixin.java、HostGuidance.java | 对实体候选、搜索、锁定框的已核对调用逐次替换。保持真实距离、寻的进度、告警和控制。 |
| SuperbVehicleStripMixin.java、VehicleHud.java | 对 LAV-150 同帧相等的直供弹数字去重。对同帧实际显示的能源逐项替换仪表，并审核 Blizzard 的重复百分比。 |
| SuperbVehicleAdapter.java、DnvVehicleAdapter.java | 通过真实储能标记读取当前与最大容量。为 DNV 1.1.64 Blizzard 加入底盘和能源支持。 |
| WeaponVehicleHudTakeoverManager.java、ClientEvents.java、TakeoverDiagnostics.java、HudTakeoverChecks.java | 记录实际逐元素绘图结果。避免把载具上的空手记录为枪械层失败。切世界清理帧，新增独立目标绘制与异常回退测试。 |
| WeaponReadout.java | 引入 TaCZ 1.2.0 的本地开镜进度与输入状态，保持腰射替代与光学切换一致。 |
| en_us.json、zh_cn.json、build.gradle、META-INF/neoforge.mods.toml、README.md、ARCHITECTURE.md | 版本、诊断标签和能源格式。 |

保留上一阶段全套功能、资源与配置。左眼单片式、双眼式、材质、模型、动画、模组图标以及右眼旧 ID 到左眼资源的迁移保持原样。

## 兼容边界

| 对象 | 接管及保留 |
| --- | --- |
| Superb Warfare 目标锁定 | 接管明确的 24×24 实体制导框。保持原装距离、计时、路径和导弹告警。其他地面坐标目标及第三方自绘未全面审计。 |
| Superb Warfare 武器栏 | 保留武器选中状态、切换和原生操作。LAV-150 对已绘制同数值的当前直供弹去重。其他车型可能仍存在重复或并列读数。 |
| DNV | Apocalypse 沿共享路径替换制导框。Blizzard 适配底盘 FE、保留跳跃充能条及特殊控制。原装混合仪表中生命、装甲、燃料、冷却和专有信息仍保留。 |
| TaCZ | 保留数字弹药，无 U 型刻度。标准准星随本地 ADS 过渡让位。特殊枪包自绘、PiP、无限弹与不同换弹动作未全面验证。 |
| CustomHUD、PhoneCore | 沿用各自优先权。电话界面活跃时原有接管暂停，仍可能同时看到其他宿主的读数。 |
| YSM、AR Recon Bird、Create、Clockwork、Valkyrien Skies | 可选接口保留，本轮未联装。 |

各元素按实际绘制结果接管。全车型、全枪包的重复准星、弹道和锁定框尚未达到全面覆盖。小窗口保留的原装告警可与仪表局部重叠。

## 实机复测

真实 Minecraft 720×520 窗口、GUI 2、Xvfb 和 Mesa 软件图形。客户端与本地专用服各自加载的 JAR 哈希见 Validation 的运行输入清单。08 为本阶段功能首轮，13–15 对应最终交付 JAR。图像来自游戏窗口，未用模拟图替代。

| 项目 | 本阶段观察和证据 |
| --- | --- |
| LAV-150 | 未戴镜的原装中央/武器栏可见同一个 64。戴镜后中央显示 64、射击后 60，服务端第一格与画面一致。底部栏保留图标、选中状态和切弹提示，省略重复数字。同轴机枪仍显示独立 64。乘客无不存在的枪械信息，并保留座位栏。摘镜恢复底部弹量与原装瞄准。截图 01–05、25、42–43。 |
| Superb Warfare 制导与炮位 | 实测 H/PJ-11 用原装寻的输入时显示青蓝框，原装距离与进度标记继续绘制。把测试目标传出范围后框消失。宿主仍认可残骸时保留残骸框，摘镜恢复原装框。T-90A 从驾驶主炮切到第二座机枪，客户端日志的武器由 Cannon 更新为 PassengerMachineGun。截图 14–15、22、24、44–48、52–53。未验证全部导弹类型及被锁定、迫近和损伤告警的触发场景。 |
| DNV | Apocalypse 导弹搜索与锁定框复用共享入口，原装制导圈、冷却和告警可见。Blizzard 真实 FE 和最大 2,000,000 FE 有效，武器栏重复百分比和原装底层 FE 条在最终版省略，跳跃充能条与生命条留在画面。切到冷冻导弹时缺弹提示、独立数字与切换操作保留。摘镜后的原装能源 UI 见首轮截图 23。截图 10–13、20–23、40–41。未实测电池充电设备、DNV 其他炮位、其他混合仪表或发射制导弹后的全流程。 |
| TaCZ | AKM 原装、佩戴、开镜、射击换弹及摘镜恢复。弹匣 30→25→30，备弹 40→35；换到带 552 的 M4A1 为 7/30，镜中心保留宿主瞄具。截图 30–35、49。第三方特殊枪包、PiP 和异常中断换弹仍未验证。 |
| PhoneCore 和 CustomHUD | 最终 JAR 联装 PhoneCore 0.2.0 与 CustomHUD 0.0.1-test。实测 P、Alt 和关闭恢复，并检查 CustomHUD 个人层和挂载状态。手机画面旁的第三方宿主读数仍可能并列。截图 36–37、50–53。 |
| 诊断 | 设置中的实测页面显示 H/PJ-11、当前座位和来自 SUPERB_GUIDANCE 的 ACTIVE。这里 ACTIVE 代表已替换当前宿主绘制调用，真实锁定仍由宿主分支决定。记录的是打开设置前最后一个游戏帧。截图 22。 |

联装日志保留了宿主缺失配方或资源、离线服务认证等真实提示。测试存档输入只用于测试，未改第三方资源、发布配置、物理或武器逻辑。

独立模式以最终 JAR 在无可选模组的客户端和专服真实进服。截图 60–66 显示原版与左眼镜对照、地形扫描、72 格背包 E/Alt 两种状态、实物拆分、悬浮提示与布局编辑器。服务端日志记录石头 16 拆成 15+1 以及眼镜附件和 45 个扩展仓槽位。
