# 第十一阶段装备、旧物迁移与容器

```mermaid
flowchart TD
    Native["生存、创造人物背包"] --> Request["服务端 Requests"]
    Bag["全息背包 BackpackMenu"] --> Slot["唯一 WornSlot"]
    Request --> Equipment["服务端装备事务"]
    Slot --> Equipment
    Legacy["旧物 ID、旧栈组件补丁"] --> Equipment
    Equipment --> Worn["arglasses:worn 附件"]
    Worn --> Render["HUD 与模型同步"]
```

| 注册或资源 | 行为 |
| --- | --- |
| `arglasses:left_glasses` | 独立单片模型，使用 `monocle/left.json`、单片 PNG 和可编辑 BBModel。没有右镜、横梁或鼻托。 |
| `arglasses:dual_glasses` | 独立双片多层几何，包含双侧支架、独立图集和 Blockbench 导出。 |
| `arglasses:right_glasses` | 原键供旧栈解码。模型入口只指向左眼资源。无合成配方、创造分类入口或专属模型贴图。 |
| `arglasses:worn` | 原 ItemStack 附件和同步编解码器维持稳定。死亡掉落规则使用服务端事件。 |
| `arglasses:storage` | 一致的尺寸和存档索引。反序列化后将保存的旧右眼栈原位替换。 |

迁移使用 Minecraft 的 `transmuteCopy`，原数量和组件补丁同时转移，包括升级、随机标题、自定义名称和显式移除项。无玩家的普通箱子或嵌套容器按原版保留数据，取至玩家物品栏时迁移。装备立即写入一个服务器附件；没有新增眼镜槽。单槽编号是 0，全息菜单眼镜网络编号仍为 `46 + 扩展格数`。创造交互新增协议 5 的快捷栏互换操作，服务端读取被指定的真实快捷栏格，并校验游戏模式、菜单、槽范围、光标与装备。

```mermaid
flowchart TD
    Frame["已绘制的投影布局"] --> Plane["SpatialPlane 逆映射"]
    Plane --> Hit["BackpackCanvas 命中"]
    Hit --> Local["BackpackScreen 原生 Slot"]
    Local --> Server["BackpackMenu 服务端点击规则"]
```

背包固定装备格取各自的菜单索引。仓储通过复用的局部向量与行列计算直接映射到该帧可见格。拖放和合成仍然采用原版菜单事务。GUI Scale 或窗口变化重新计算布局与反投影。背包编辑时可见轻量三轴和可选吸附网格，目标中心被更高图层截获时显示提示。

[YSM 头部变换及连线](ysm.md)
