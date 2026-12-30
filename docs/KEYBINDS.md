# 按键与转盘速查 · 新装默认值
 
机头和镜头回正后退出自由观察，鼠标恢复控制机头。回正和自由观察默认未绑定。

在 Minecraft 的「选项 → 控制 → 按键绑定」搜索中文功能名。表内按键映射可以重绑。旧配置会保留个人键位。装入其他模组后的实际冲突请以该页面为准，本次没有做整合包全量冲突测试。

|默认键|动作|前提与结果|
|---|---|---|
|G|全息指令盘|按下打开，松开保持，再按关闭。探索与脱困要求已佩戴眼镜|
|V|主动脉冲扫描|短按在脚下启动，默认按住约 350 毫秒后进入瞄准，松开对准有碰撞的表面释放。失焦、禁用或冷却可取消|
|F8|全息地图|佩戴眼镜，在游戏中打开地图|
|B|操作全息沙盘|靠近已启动的控制台，进入三维面板|
|K|武装任务|具备兼容武装和权限时进入选区或确认，任务规则见原武装指南|

E 是原版物品栏键。能使用全息背包时会进入对应界面。机械鸟画面可双击进入控制，Esc 退出。它们不额外注册为本表的按键。对话框、背包等界面会拦截部分输入。

## 飞行和界面

|默认操作|功能和限制|
|---|---|
|W / S，A / D|接管时沿机头水平方向前后移动、左右平移。使用原版移动绑定|
|鼠标、空格、左 Shift|鼠标转动机头和视角，原版跳跃和潜行分别升降。低头不命令下降|
|左 Ctrl、X|按住原版疾跑键加速。按住机械鸟紧急制动键停止，建议先松开方向键再松 X。X 可重绑|
|F5、滚轮|全屏接管时依次切换机头、纯光学、尾随，再回机头。尾随时滚轮调距，Ctrl 加滚轮沿用原镜头倍率控制。F5 跟随原版视角绑定|
|Esc|全屏飞行退出接管。转盘中先退一级，在根页关闭。关掉转盘才恢复飞行输入|
|Tab、退格键|一级盘打开更多，子页返回。退格键也能返回|
|左键、右键|指向扇区后松开左键执行，右键收藏。中心右键打开更多或返回|
|Shift 加右键、Ctrl 加滚轮|将可执行的子项固定到首页靠后位置，或调整当前扇区顺序。脱困入口保留|
|Alt 加左键拖动或滚轮|科技升级页预览当前装备款式，松开后才可点击升级|
|Shift 加点击垂直剖面|在当前观察盘选择剖切方向或居中局部范围|

按键冲突请在原版控制页检查，特别留意第三方模组的 X、G、B 和 V。鼠标手势、Tab、Esc 和菜单内组合键不单独注册。

## 默认未绑定

以下是源码注册的可选映射。设置后通常按一次触发，需满足对应场景条件。旧文档中 H、O、M、N、U 等快捷键不能作为本包默认值。

|功能|映射键名|使用条件|
|---|---|---|
|编辑全息布局|`key.arglasses.editor`|佩戴眼镜，满足对应页面或模块的使用条件|
|打开全息背包|`key.arglasses.backpack`|佩戴眼镜，满足对应页面或模块的使用条件|
|打开升级控制台|`key.arglasses.upgrades`|佩戴眼镜，满足对应页面或模块的使用条件|
|锁定或解除目标|`key.arglasses.lock`|佩戴眼镜，满足对应页面或模块的使用条件|
|切换手动数据显示|`key.arglasses.details`|佩戴眼镜，满足对应页面或模块的使用条件|
|设置 AR 导航点|`key.arglasses.waypoint`|佩戴眼镜，满足对应页面或模块的使用条件|
|切换载具弹道分析|`key.arglasses.mounted_analysis`|载具分析可用|
|最小化 / 恢复侦察摄像头|`key.arglasses.camera_minimize`|有可操作机械鸟或镜头|
|切换机械鸟自由观察|`key.arglasses.bird_free_look`|有可操作机械鸟或镜头|
|机械鸟摄像头回正|`key.arglasses.bird_center_look`|有可操作机械鸟或镜头|
|切换机械鸟观察视角|`key.arreconbird.camera_toggle`|有可操作机械鸟或镜头|
|机械鸟目标锁定|`key.arreconbird.target_lock`|有可操作机械鸟或镜头|
|自动跟随机械鸟锁定目标|`key.arreconbird.auto_follow_target`|有可操作机械鸟或镜头|
|接管或退出|`radial.arglasses.pilot`|附近有可控制的机械鸟|
|打开机械鸟转盘|`radial.arglasses.bird_shortcut`|有可操作机械鸟或镜头|
|电子扫描|`radial.arglasses.scan`|佩戴眼镜，满足对应页面或模块的使用条件|
|背包|`radial.arglasses.backpack`|佩戴眼镜，满足对应页面或模块的使用条件|
|科技升级|`radial.arglasses.tech_menu`|佩戴眼镜，满足对应页面或模块的使用条件|
|打开合成区|`radial.arglasses.craft_grid`|佩戴眼镜，满足对应页面或模块的使用条件|
|配方书|`radial.arglasses.craft_book`|佩戴眼镜，满足对应页面或模块的使用条件|
|搜索配方|`radial.arglasses.craft_search`|佩戴眼镜，满足对应页面或模块的使用条件|
|收藏配方|`radial.arglasses.craft_favorites`|佩戴眼镜，满足对应页面或模块的使用条件|
|最近合成|`radial.arglasses.craft_recent`|佩戴眼镜，满足对应页面或模块的使用条件|
|合成设置|`radial.arglasses.craft_settings`|佩戴眼镜，满足对应页面或模块的使用条件|
|智能核心设置|`radial.arglasses.smart`|佩戴眼镜，满足对应页面或模块的使用条件|
|装备预设|`radial.arglasses.presets`|佩戴眼镜，满足对应页面或模块的使用条件|
|通知中心|`radial.arglasses.notices`|佩戴眼镜，满足对应页面或模块的使用条件|
|自动整理|`radial.arglasses.sort_bag`|佩戴眼镜，满足对应页面或模块的使用条件|
|合并堆叠|`radial.arglasses.stack_bag`|佩戴眼镜，满足对应页面或模块的使用条件|
|补充主库存已有堆叠|`radial.arglasses.transfer_bag`|佩戴眼镜，满足对应页面或模块的使用条件|
|搜索与筛选|`radial.arglasses.search_bag`|佩戴眼镜，满足对应页面或模块的使用条件|
|智能仓储|`radial.arglasses.warehouse`|佩戴眼镜，满足对应页面或模块的使用条件|
|绑定当前容器|`radial.arglasses.bind_container`|佩戴眼镜，满足对应页面或模块的使用条件|
|扫描附近容器|`radial.arglasses.bind_near`|佩戴眼镜，满足对应页面或模块的使用条件|
|快捷存入|`radial.arglasses.quick_deposit`|佩戴眼镜，满足对应页面或模块的使用条件|
|锁定或解锁场景|`radial.arglasses.scene_lock`|佩戴眼镜，满足对应页面或模块的使用条件|
|全局智能避让|`radial.arglasses.avoidance`|佩戴眼镜，满足对应页面或模块的使用条件|
|敌我识别|`radial.arglasses.identification`|佩戴眼镜，满足对应页面或模块的使用条件|
|摄像头设置|`radial.arglasses.lens`|佩戴眼镜，满足对应页面或模块的使用条件|
|地图性能|`radial.arglasses.perf`|佩戴眼镜，满足对应页面或模块的使用条件|
|快捷键设置|`radial.arglasses.binds`|佩戴眼镜，满足对应页面或模块的使用条件|
|全息存储|`radial.arglasses.tech_storage`|佩戴眼镜，满足对应页面或模块的使用条件|
|环境扫描|`radial.arglasses.tech_scan`|佩戴眼镜，满足对应页面或模块的使用条件|
|通讯模块|`radial.arglasses.tech_comms`|佩戴眼镜，满足对应页面或模块的使用条件|
|生物识别|`radial.arglasses.tech_id`|佩戴眼镜，满足对应页面或模块的使用条件|
|机械鸟动力|`radial.arglasses.tech_power`|有可操作机械鸟或镜头|
|机械鸟导航|`radial.arglasses.tech_nav`|有可操作机械鸟或镜头|
|光学模块|`radial.arglasses.tech_optics`|佩戴眼镜，满足对应页面或模块的使用条件|
|全息显示|`radial.arglasses.hud`|佩戴眼镜，满足对应页面或模块的使用条件|
|装备升级|`radial.arglasses.equipment`|佩戴眼镜，满足对应页面或模块的使用条件|
|布局|`radial.arglasses.editor`|佩戴眼镜，满足对应页面或模块的使用条件|
|惯性|`radial.arglasses.physics`|佩戴眼镜，满足对应页面或模块的使用条件|
|详情|`radial.arglasses.details`|佩戴眼镜，满足对应页面或模块的使用条件|
|锁定|`radial.arglasses.lock`|佩戴眼镜，满足对应页面或模块的使用条件|
|提前量|`radial.arglasses.lead`|佩戴眼镜，满足对应页面或模块的使用条件|
|投掷|`radial.arglasses.deploy`|佩戴眼镜，满足对应页面或模块的使用条件|
|摄像头|`radial.arglasses.view`|佩戴眼镜，满足对应页面或模块的使用条件|
|窗口|`radial.arglasses.window`|佩戴眼镜，满足对应页面或模块的使用条件|
|自由观察|`radial.arglasses.look`|佩戴眼镜，满足对应页面或模块的使用条件|
|镜头回正|`radial.arglasses.center`|佩戴眼镜，满足对应页面或模块的使用条件|
|环绕玩家|`radial.arglasses.orbit`|佩戴眼镜，满足对应页面或模块的使用条件|
|定点盘旋|`radial.arglasses.fixed`|佩戴眼镜，满足对应页面或模块的使用条件|
|跟随|`radial.arglasses.follow`|佩戴眼镜，满足对应页面或模块的使用条件|
|悬停|`radial.arglasses.hover`|佩戴眼镜，满足对应页面或模块的使用条件|
|巡逻规划|`radial.arglasses.patrol`|佩戴眼镜，满足对应页面或模块的使用条件|
|召回停肩|`radial.arglasses.recall`|佩戴眼镜，满足对应页面或模块的使用条件|
|回收|`radial.arglasses.recover`|佩戴眼镜，满足对应页面或模块的使用条件|
|返回起始点|`radial.arglasses.return`|佩戴眼镜，满足对应页面或模块的使用条件|
|资源探测|`radial.arglasses.explore`|佩戴眼镜，满足对应页面或模块的使用条件|
|紧急脱困|`radial.arglasses.escape`|佩戴眼镜，满足对应页面或模块的使用条件|
|隐藏辅助投影|`radial.arglasses.veil`|佩戴眼镜，满足对应页面或模块的使用条件|
|战争沙盘|`radial.arglasses.table`|佩戴眼镜，满足对应页面或模块的使用条件|
|打开地图|`radial.arglasses.atlas`|佩戴眼镜，满足对应页面或模块的使用条件|
|俯视|`radial.arglasses.top`|佩戴眼镜，满足对应页面或模块的使用条件|
|定位玩家|`radial.arglasses.player`|佩戴眼镜，满足对应页面或模块的使用条件|
|定位机械鸟|`radial.arglasses.locate_bird`|有可操作机械鸟或镜头|
|航点|`radial.arglasses.nav`|佩戴眼镜，满足对应页面或模块的使用条件|
|取消导航|`radial.arglasses.clear`|佩戴眼镜，满足对应页面或模块的使用条件|
|死亡记录|`radial.arglasses.deaths`|佩戴眼镜，满足对应页面或模块的使用条件|
|临时共享|`radial.arglasses.map_share`|佩戴眼镜，满足对应页面或模块的使用条件|
|转盘设置|`radial.arglasses.settings`|佩戴眼镜，满足对应页面或模块的使用条件|

## 沙盘面板内操作

以下为面板事件，不是可独立重绑的全局按键。

|操作|效果|
|---|---|
|左拖、右拖、中拖、滚轮|旋转、取景平移、移动显示位置、缩放|
|双击主盘已生成位置|放大子盘，机械鸟附近优先查看图传|
|W / A / S / D|按世界北、西、南、东扩展主盘。Shift 配合收边，先回中并解除位置锁定|
|L|锁定或解锁当前视图|
|左右键点击水平剖面或地下层厚度|加减一格，Shift 加减八格|
|Ctrl 点击非历史表面|资源图层打开时，尝试选择点击点附近的资源并启动导航|

G 内的资源筛选、目标切换、采集、暂停、恢复和退出使用按钮。没有给每个按钮额外设固定快捷键。


## 操作补充

飞行仪表跟随机械鸟接管会话，未增加按键。SPD 为水平速度，ALT 是世界 Y，下方带正负号的是垂直速度。HOME 的正角度向机头右侧，负角度向左侧。左上阶梯表示距通信距离上限的余量，右上为电量。

## CP9 使用提示

在科技升级界面按住 Alt 检查模型，配合左键拖动旋转、滚轮缩放，松开 Alt 返回。属于界面手势，无法在按键列表重绑。检查时不能点击购买。
