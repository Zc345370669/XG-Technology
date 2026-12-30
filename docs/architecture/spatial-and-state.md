# 绘制、输入和持久化

## HUD 主链

```mermaid
flowchart LR
    Scene["游戏状态、相机及伤害事件"] --> Decision["显示策略和防抖"]
    Decision --> Space["优先级布局与弹簧"]
    Style["布局和材质配置"] --> Space
    Space --> Plane["齐次投影矩阵"]
    Plane --> Gui["原版 GUI 顶点提交"]
```

ClientEvents 在层实际由 AR 接管时取消对应原版层，并根据 HudModule 统一调度屏幕投影。世界物体的数字、轨迹、血条、扫描继续进入世界绘制阶段。准星与依赖真实瞄准坐标的标记保留屏幕中心基准。

SpatialPlane 把旋转平面映射为齐次坐标，GPU 完成透视除法。HologramRenderer 按模块作用域切换投影并提交缓冲，恢复原版投影及顶点排序。同层透明模块按远到近绘制。GUI 深度与光学深度分离。HudSpace 读取相机角速度与玩家运动，按模块深度调整转头位移，弹簧负责限幅和平滑恢复。

避让使用面板描述框、准星安全区、目标的世界投影与高优先级模块占用范围。空间不足时调低透明度。多行动态图标、复杂屏幕叠加以近似范围处理。

## 背包

```mermaid
flowchart LR
    Data["服务器菜单与持久附件"] --> Slot["原版槽 ID"]
    Edit["布局与展开进度"] --> Plane["冻结的本帧平面"]
    Plane --> Draw["面板与格子绘制"]
    Plane --> Ray["鼠标反投影"]
    Ray --> Slot
```

BackpackCanvas 保存最近一帧的面板顺序、槽位格和投影。射线与平面相交，再读取格子及实际槽 ID。合成翻面保留第七阶段的输入门。普通展开期间槽位可用。关闭时只显示瞬时轮廓，服务端容器立即关闭。YSM 或原版实体预览边界来自投影后的面板。

## 向后兼容的数据

- 截至第九阶段，Mod ID、原版及扩展槽位索引、网络协议号与编解码器沿用第七阶段语义。第十阶段把装备容器改为单槽并更新网络协议号，详见 equipment.md。
- 玩家附件 arglasses:worn、arglasses:storage、已有升级及命名种子组件沿用既有存档 ID。
- arglasses-layout.properties 保留旧布局字段及枚举名称，同时增补准星、弹药、警告。
- arglasses-projection.properties 继续读取旧的画质、效果、归属、材质和 YSM 参数。新增配置使用 display.*、space.*、material.*。
- 对单个模块可增补 space.motion.health=1（0–2 倍）、space.damping.health=13（6–24）及 space.direction.health=-1（-1 至 1）。未填写时由全局设置和模块位置决定。
- 当前世界的导航点和战斗专注为客户端瞬态，避免把临时状态写入服务端存档。
