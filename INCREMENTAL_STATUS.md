# 第 39 阶段 · Checkpoint(8)

本轮以 Checkpoint(7) 为唯一源码基线。[本轮变更、验证矩阵与限制](CHECKPOINT_8.md) · 本轮证据（历史交付包）

## 以下为早期检查点记录

# 第 39 阶段增量验收

唯一基线为 `XGTechnology_v0.20.13-fusion-alpha_Work_Checkpoint(2).zip`，模组版本保持 v0.20.13-fusion-alpha。此前测试记录用于其原始场景和版本。即使整体功能保留，修改了共享仓储协议、库存提交或地图采样的路径仍应使用本轮对应证据。

| 功能 | 模块和本轮变动 | 状态 | 最近有效测试和证据 | 需继续验证 |
| --- | --- | --- | --- | --- |
| 批量绑定、解绑、移动、整理、存取 | `warehouse/WarehouseService`、`WarehouseStore`、`WarehousePanel` | 部分完成 | 本轮 GameTest 实际写入木桶，覆盖移动、拒绝非所有者、去重、部分成功、整理和存取；图形客户端成功输入物品 ID 并实际批量取出 3 个圆石 | 需继续验证多人真实输入、容器满和批量绑定／解绑 UI |
| 自动物流 | `WarehouseAutomation`、`WarehouseSettings`、`LogisticsPolicy` | 部分完成 | 本轮真实木桶、黑白名单、红石高／低和容器更换用例；配置迁移与保存用例 | 需验证在真实游戏时间下长时间轮转、多个在线玩家、战斗暂停与各类第三方容器 |
| 共享仓储权限和限额 | `WarehouseStore` 和 `WarehouseAllowance` 算法继承；合成和批量调用修改 | 部分完成 | 基线真实 GameTest 验证旧限额持久化／日期；本轮两组服务端玩家与真实木桶验证扣额、撤权与拒绝陈旧计划，成员快照编解码 | 批量管理中的离线成员和重启后实服存档 |
| 远程供料合成 | `WarehouseService.commitCraftPlan`、`CraftReservations` | 部分完成 | 本轮真实木桶供应四块木板并经原版配方领取工作台；竞争计划、撤权及回滚 GameTest | 预约仅限一次同步提交；跨网络配方需要依赖视图选择，仍需验证交叠标签与多网络额度组合 |
| 异常恢复 | `WarehouseRecovery`、`InventoryTransaction`、`WarehouseShutdown` | 部分完成 | 本轮木桶写失败回滚；开发服与正式服 JAR 在预置标记启动后锁定写入，管理员确认恢复，正常关服 | 区块、玩家数据与 SavedData 独立保存，仍缺少可安全自动重放的跨文件事务；真实强制退出及生产服压力未覆盖 |
| 仓储和测绘科技 | `WarehouseAutomation`、`SurveyProfile`、`MapAtlas`、`HologramMapScreen` | 部分完成 | 两种科技的 Lv.0 与 Lv.5 预算 GameTest，采样和视图仍使用原有真实加载区块检查 | 需覆盖 F8 真实测绘画面、多区域历史存档及长期 FPS |
| TP 点数和创造隔离 | `core/smart/PlayerTech`、`TechLedger`，无业务修改 | 已完成，沿用此前测试 | `validation/stage39-restoration` 内 TP 证据 | 无本轮专项复测 |
| 原有 E 布局、Alt、角色预览、3D 合成翻转 | `BackpackMenu` 和旧图形投影未改；仓储框内界面、文本聚焦按键优先级及供料变化 | 已完成，沿用此前测试 | `validation/stage39-restoration` 内 E 道路、相机控制与翻转录像 | 本轮复测范围为仓储子页及实际供料 |
| G、V、双布局 | 原有键位、控制及共用布局未改 | 已完成，沿用此前测试 | `validation/stage39-restoration` 内回归记录 | 无本轮专项复测 |
| TaCZ 1.2.0、SBW 已验收场景和机械鸟防抖 | 源码与配置未改 | 已完成，沿用此前测试 | `validation/stage39-restoration` 内实机日志、截图与录像 | 移动载具、空中火控和实机边界仍未覆盖 |
| YSM 自定义模型实机 | 保留原适配 | 环境限制，暂时无法验证 | `validation/stage39-restoration/logs/field-ysm-148.log` | 历史 Linux 虚拟机被 YSM 原生运行组件拒绝；本轮不重复 |
| Create 动态结构系列、Endless Gravity、Touhou、JEI/EMI | 既有兼容逻辑未改，已验收场景按宿主和版本继承 | 部分完成 | `COMPATIBILITY.md` 的历史档案和本轮构建 | 未验证组合维持未验证 |
