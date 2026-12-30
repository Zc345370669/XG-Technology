# 功能保留与迁移核对清单

## 基线

| 项目 | 本次源码基线 |
|---|---|
| ARGlasses | `ARGlasses_v0.19.8-alpha_Build_Verified_Complete(1).zip` |
| AR Recon Bird | `ARReconBird_v0.63.0-alpha_Complete(1).zip` |

上传的两个机械鸟检查点内容一致，其内嵌 ZIP 与上述机械鸟完整包的 SHA-256 相同。

## 旧注册表映射

| 注册表 | 旧值 | 融合版读取结果 |
|---|---|---|
| Item | `arreconbird:recon_bird` | `arglasses:recon_bird` |
| Item | `arreconbird:recon_bird_spawn_egg` | `arglasses:recon_bird_spawn_egg`，旧物品解码和命令可用 |
| EntityType | `arreconbird:recon_bird` | `arglasses:recon_bird` |
| Item | `arglasses:left_glasses`、`arglasses:dual_glasses` | 沿用 |
| Item | `arglasses:right_glasses` | 原兼容读取及左眼外观，接触时继续迁移 |
| Data Component | `arglasses:name_seed` | 沿用，同一套种子生成规则 |
| Attachment / Menu | `arglasses:worn`、`equipment_return`、`storage`、`backpack` | 沿用原注册名和解码方式 |

新组件 `arglasses:device_uuid` 保存三种设备的身份。旧机械鸟实体直接沿用其 Minecraft 实体 UUID，旧版尚无 UUID 的包装物品首次取得新 UUID。部署与回收沿用该 UUID 并保留随机名称种子、自定义名和机械鸟模块数据。核心 UUID 与名称独立。已有眼镜的随机种子、装备附件、背包和原版布局文件继续读取。

## 验证步骤

1. 关闭服务端及游戏。运行 `python3 tools/stage_legacy_world.py <旧世界目录> <新的工作目录>`。
2. 工具生成 `original-backup`、`fusion-world` 和 `SHA256.json`。原世界保持只读，目标存在时终止。再次运行不会在目标中新增或复制设备。
3. 使用融合 JAR 打开 `fusion-world`。核对装备、容器、掉落物、机械鸟、所属玩家、任务和储物。关闭并重启验证。
4. 眼镜已有布局与校正需从原实例的 `config` 一同复制。原 `arglasses-*.properties` 与 `arreconbird-hologram.properties` 格式继续可读。
5. 发现异常时保留日志并退回 `original-backup`。新 ID 写入以后，旧模组需要原始备份。

## 功能保留

| 功能 | 融合处理 |
|---|---|
| 眼镜模型、UV、纹理、72 格空间背包、HUD、扫描和锁定三角动画 | 迁入原源码及资源，保留原测试 |
| 机械鸟模型、动画、导航、跟随、任务、回收、返航和控制 | 完整迁入原源码，保留飞行、导航、存储和协议测试 |
| 机械鸟窗口 | 增加原布局编辑器组件，独立摄像通道和设备授权 |
| 旧实体和容器 | 使用测试专用世界进行真实保存、换 JAR 和再次读取实验，见 `TEST_REPORT.md` |
| 对旧 mod ID 订阅的第三方私有脚本 | 需要把指令或资源引用改为 `arglasses`，注册别名覆盖本项目已知物品及实体 |

## 第 28 阶段

- [x] 原版 Fusion v0.20.1 写出的世界由 v0.20.2 克隆读取。眼镜保存的弹道等级、机械鸟实体 UUID 与所有者均实测保持。
- [x] 备份副本及原始基准存档 SHA-256 在升级验证后保持一致。
- [x] 旧布局设置继续读取已保存的强度和位置。只有缺失的惯性字段采用新默认 85%。
- [x] 原旧 mod ID 迁移与设备注册自动测试随完整构建通过。

## v0.20.4

- 通过上一版本布局键读取旧摄像窗参数。新增的热量与蓄力布局键缺失时使用新默认值。
- 武器弹量默认使用单行数字。可在武器面板设置打开原有详细面板。
- 网络设备 ID 与相机租约沿用融合版协议。测试包括同版本客户端连接、摄像窗状态变化和加载测试世界。
