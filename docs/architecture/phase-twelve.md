# 双视角背包与世界扫描

## 输入与存储

```mermaid
stateDiagram-v2
    state "关闭" as Closed
    state "观察" as Observe
    state "等待权威容器" as Request
    state "互动" as Interact
    Closed --> Observe: E 或 B
    Observe --> Closed: E 或 B
    Observe --> Request: Alt
    Request --> Interact: 容器正常抵达
    Request --> Observe: Alt 或请求超时
    Interact --> Observe: Alt
    Interact --> Closed: E 或 Escape
    Request --> Closed: 关闭或失去资格
    Observe --> Closed: 世界或焦点变化
    Interact --> Closed: 世界或焦点变化
```

`SpaceBackpack` 用 `BackpackSession` 维持模式和可反向播放的时钟。在观察模式不创建 Screen，Minecraft 继续处理实体移动、相机、快捷栏、攻击与使用。桌面输入权限随原生服务器容器 Screen 开启及关闭。失效或晚到的菜单按容器 ID 回收。

`BackpackWatch` 只向本人同步 45 格扩展仓。首次订阅发送全量，只有值变化时才重新发送。主背包、护甲、快捷栏、眼镜槽沿用现有同步。客户端以世界和订阅序号丢弃旧包。观察路径使用只读镜像视图，真正的拖拽或 Shift 移动仍由 `BackpackMenu` 的既有槽和原版容器事务完成。专用服的快照逻辑只引用公共类。

## 投影与命中

```mermaid
flowchart TD
    Camera["当前摄像机 · 第一或第三人称"] --> Motion["SpatialMotion · 视差和惯性"]
    Profile["LayoutSettings · 每视角布局"] --> Layout["BackpackLayout"]
    Motion --> Layout
    Layout --> Plane["SpatialPlane · 独立 X Y Z 和透视矩阵"]
    Plane --> Canvas["BackpackCanvas · 背面到前面"]
    Plane --> Hit["射线与同一平面求交"]
    Hit --> Menu["BackpackScreen → 原版槽操作"]
```

背包视觉面板使用摄像机空间三维平面，逐模块给定深度、旋转和透视。屏幕桥接负责游戏物品图标、文字和交互。点击使用当前绘图的逆变换，动画早期和窗口重排时暂停点选。人物模型继续通过游戏实体渲染器绘制。第一人称设计为靠两侧，第三人称缩小靠侧，给实际人物留出中心。HUD 的原有可调摄像机投影、部分控制台按钮和原版配方书仍使用已有屏幕交互桥接。

## 扫描

`Targets` 继续使用原有可见性规则、缓存和到达条件。关闭波面或降低画质不改变目标发现。单次 `ScanWorld` 球面分带使用相机世界位置，反射上限 16–48 条已加载区块的首阻挡面射线，每刻最多六条，标记随同一波半径抵达。读取首阻挡面时无需读取容器内容。当前目标使用实体插值坐标、包围体和深度测试绘制空间识别框，原来的 `ModelHalo` 提供真实模型外轮廓。名称、生命和效果继续由同一识别信息面板显示。
