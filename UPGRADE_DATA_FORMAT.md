# 科技玩家数据格式

玩家可序列化附件 `arglasses:player_tech` 保存模块 ID 到整数等级的映射，以及 `migrated` 一次性迁移标志。ID 为 `storage`、`scan`、`communications`、`identification`、`power`、`navigation`、`optics`。个位取值限制 0–5。收到购买包时会核对模块当前等级与请求中的预期级别，旧请求不能对同一级重复扣款。
