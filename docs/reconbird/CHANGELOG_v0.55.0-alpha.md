# AR Recon Bird v0.55.0-alpha — 导航碰撞安全性修复

开发基线：用户上传的 `ARReconBird_v0.54.0-alpha_Validated_Complete(2).zip`。

## 本阶段实际修改
- NavigationModule.clearPath 原本只使用方块射线，现增加沿路径每 0.5 格采样机械鸟完整 AABB 碰撞体积。
- 检查体积四角所在区块是否可模拟；未知区块一律不判定为安全。
- 每次检测路径限制在 32 格内，避免远距离同步扫描造成严重性能开销。
- 更新 Gradle 项目版本为 0.55.0-alpha，保留所有现有资源、模型、动画与模块。

## 构建与验证边界
- 已尝试 `./gradlew --offline compileJava`，但 Wrapper 仍尝试下载 Gradle 8.14.3，网络不可达，未进入编译。
- 本阶段未成功生成 v0.55.0-alpha JAR，未运行游戏或多人测试。
- 压缩包中的 validation/ 是 **v0.54.0-alpha 的历史验证记录**，不代表 v0.55.0-alpha 通过构建。
- 当前仅实现局部碰撞检查增强，不代表完成跨机器联机、高延迟测试、全局避障或动态实体预测。
