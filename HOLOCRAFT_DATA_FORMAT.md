# HoloCraft 玩家数据

玩家的 `neoforge:attachments` 下保存 `arglasses:holocraft`。格式 1 包含 `version`、`unlocked`、`pending`、最多 64 个配方 ID 的 `favorites` 和最多 16 个配方 ID 的 `recent`。最近合成按新到旧保存。

`arglasses:holocraft_locks` 保存稳定的原版和扩展库存槽号。缩容与禁用仅改变本菜单的访问范围。解锁和锁格数据由 NeoForge 在玩家重生时复制。

玩家早期的真实合成历史来自 `minecraft:crafted` 下的 `minecraft:crafting_table`。登录迁移具有幂等性。管理员可在权限等级 2 下使用 `/xgholocraft unlock <players>` 补发。背包中的工作台物品不构成迁移依据。当前网格、键鼠携带项、会话令牌与请求序号均为会话状态。

迁移已使用第 37 阶段实际创建的原版工作台合成统计与玩家档案验收。
