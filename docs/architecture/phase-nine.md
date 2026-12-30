# 第九阶段客户端数据流

```mermaid
flowchart LR
  Camera["相机与游戏光照"] --> Space["HudSpace"]
  Content["HUD 内容测量与目标投影"] --> Space
  Config["布局及模块策略"] --> Space
  Space --> Avoid["SpatialAvoidance"]
  Avoid --> Motion["SpatialMotion"]
  Motion --> Render["SpatialPlane 与渲染作用域"]
```

ClientEvents 先读取注册模块的实际可见性，合并警告、Boss 项和状态效果的尺寸。HudSpace 以准星、实际实体 AABB 与准星所指方块 AABB 投影为保护区，高优先级模块先占位，随后尝试有限距离的纵向、横向和对角位移。静止时延迟释放旧的避让目标坐标。准星、弹道尺及指向伤害标记沿用精确基准。

EnvironmentLight 区分方块光、天空光和天空暗度，每 125 ms 采样一次，边框/玻璃用独立时间常数插值。HologramRenderer 作用域恢复投影、顶点排序和着色器颜色。自动降低预算只影响光带、噪点和额外装饰，物品、文字与关键警示继续运行。调试级日志记录预算切换。

```mermaid
flowchart LR
  Layout["布局、视口、动画"] --> Frame["BackpackCanvas 绘制快照"]
  Frame --> Pixels["绘制面板与槽位"]
  Frame --> Hit["同帧射线求交"]
  Hit --> Menu["服务端槽位事务"]
```

输入事件不更新动画时间。鼠标和键盘操作沿用原版菜单，背包画静止时复用格子映射。合成翻面保留保护门控。编辑历史记录本地布局，不记录或回滚容器事务。原有存档组件、配置及数据包继续兼容。

新增配置位于 arglasses-projection.properties，以 space.avoidDistance、space.avoidHoldMillis 控制全局避让，用 space.animation、space.priority 及 material.info 前缀声明每模块覆盖。原有布局仍由 arglasses-layout.properties 保存。
