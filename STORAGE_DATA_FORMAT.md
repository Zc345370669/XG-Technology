# XG Storage 数据格式

存档文件：`<world>/data/xg_storage_networks.dat`，`SavedData` 版本 `1`。

```text
version: int = 1
networks: List<Compound>
  id: UUID
  name: String(<=32)
  owner: UUID
  category: String(<=16)
  created: long
  members: List<Compound>
    id: UUID
    access: OWNER|ADMIN|MEMBER|INSERT|READ
bindings: List<Compound>
  id: UUID
  network: UUID
  dimension: ResourceLocation
  pos: long (BlockPos.asLong)
  name: String(<=64)
  category: String(<=24)
  priority: 0..100
  insert: boolean
  extract: boolean
audit: List<Compound>
  time: long
  player: UUID
  action: String
  item: String
  count: int
  network: String
  result: String
```

## 迁移规则

- 未知版本高于当前版本时拒绝加载，避免新版存档被旧版覆盖。
- 未知权限枚举不授予任何能力。
- 网络缺失时孤立绑定被丢弃；删除网络时同时移除其绑定，但不会触碰世界容器。
- 名称和控制字符在写入前裁剪；不持久化客户端缓存中的物品列表。

## 事务不变量

1. 绑定只保存坐标，不保存容器对象。
2. 物品数量永远从容器实时读取。
3. 取出、存入失败时回滚已移动部分。
4. 容器所在区块未加载时不访问，也不触发加载。
