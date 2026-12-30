# 第 23 阶段：HUD 接管与瞄准呈现

v0.19.4-alpha 以提交的 v0.19.3-alpha 完整包为唯一源码基线。Minecraft 1.21.1，NeoForge 21.1.235，Java 21，Gradle 8.14.3，NeoGradle 7.1.38。所有联装对象均为可选。

## 绘制路径

```mermaid
flowchart LR
  A["宿主绘制入口"] --> B["确认玩家、装备与武器"]
  B --> C["提交可见的 AR 元素"]
  C --> D["消费同帧接管凭据"]
  B --> E["宿主原绘制"]
  C --> E
```

`ClientEvents` 在每个 GUI 帧清除 `WeaponVehicleHudTakeoverManager` 的提交状态。宿主的绘图上下文、元素、入口和载具或物品身份必须匹配。每个来源只在已提交可见替代绘制后取消对应方法。关闭 HUD、退出武器、切换座位、手机占用、离开世界或绘制失败时由宿主负责显示。

| 来源 | 接管范围 | 保留范围 |
| --- | --- | --- |
| TaCZ 1.2.0 | 弹药信息专层；普通第一人称非开镜的内置准星贴图调用 | 命中提示、击杀提示、枪包专用准星、动画隐藏、第三人称与开镜瞄具、单独的其他专层 |
| Superb Warfare 0.8.9.2 | 已验证载具数据下的单独武器栏及适配的独立弹药文字；有效手持数据时的 `ammo_bar`；LAV-150 直供弹的第一人称原文字调用 | 混合瞄准层、瞄具、锁定框、告警、特殊弹药箱、原始航向与速度等 |
| DNV | 1.1.64 已核对底盘可读状态；无新增独立隐藏逻辑 | 其全部未经核对的元素 |
| CustomHUD、PhoneCore | 沿用原归属。新增武器路径受手机占用和宿主优先级保护 | 宿主自行绘制的未替换部分 |
| Create、Clockwork、Valkyrien Skies | 沿用物理数据接口 | 未发现本阶段可安全取消的 HUD 来源 |

## 读数

TaCZ AR 面板删去 U 型弹匣刻度，保留数字弹量与弹匣容量、备弹、换弹、模式。数据不足、投影尺寸不合适或使用已知会冲突的开镜设置时保留原装信息。原装瞄具不移动，TaCZ 准星替代只采用宿主原本要绘制的像素中心，准星位置不代表弹丸在所有距离上的轨迹。

`VanillaTrajectory` 将实际模拟碰撞和目标平面样本分开。`AimOverlay` 将碰撞加号与建议提前量菱形投影到各自的世界位置，保留飞行时间、下坠和炮口仰角读数。原有长横尺、竖尺不再用于这个 AR 瞄准界面。`MountedAim` 从挂载武器的已验证发射快照计算地形基线。仅在范围、加载区块和离散飞行边界内碰撞地形时显示青蓝加号。最多 96 步，稳定方向时隔刻复用。它代表无散布的地形模型；武器的真实散布、实体动态碰撞与联机时序可使实弹偏离。`MountedAim` 的提前量来自原有截获解，飞行路径被遮挡时不给出有效建议。

## 外部入口依据

- [TaCZ 1.2.0 NeoForge 源码发行标签](https://github.com/MCModderAnchor/TACZ/tree/1.2.0-neoforge-1.21.1)
- [Superb Warfare 0.8.9.2 NeoForge 热修发行](https://modrinth.com/mod/superb-warfare/version/izD7dnxq)
- [DNV 1.1.64 的 SBW 0.8.9.1 文件](https://www.curseforge.com/minecraft/mc-mods/sbw-doggies-new-vehicle/files/9257779)
