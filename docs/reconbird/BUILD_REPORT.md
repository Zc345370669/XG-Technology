# 第 25 阶段构建报告

日期为 2026-11-26（智利当地时间）。开发源取自上传包的 `source/`。原始包包含 v0.23.0 历史 JAR，本阶段使用项目的 v0.24.0 源码构建。

| 检查 | 结果 | 证据 |
|---|---|---|
| Java 21 工具链 | 已通过 | Temurin 21.0.13.1，`java` 与 `javac` 实际运行 |
| Gradle Wrapper | 已通过 | 8.14.3 发行包匹配配置中的 SHA-256，`./gradlew --version` |
| Minecraft / NeoForge / NeoGradle | 已通过 | 1.21.1 / 21.1.235 / 7.1.38 完成解析与编译准备 |
| 完整构建 | 已通过 | 修复物品图集路径后重新执行 `clean build`，返回 `BUILD SUCCESSFUL`，17 项任务实际执行，另 23 项为最新状态 |
| 新版 JAR | 已通过 | `arreconbird-0.25.0-alpha.jar` 的 NeoForge 元数据版本为 `0.25.0-alpha`，并复核图标、实体类和资源条目 |

## 首次构建受阻及恢复

1. 原包 Wrapper 首次直接下载发行包时返回 `Network is unreachable`。通过工作环境的 HTTPS 代理下载相同发行包，按 Wrapper 内置 SHA-256 校验后加入其缓存。
2. 环境原先的 Gradle 参数指向无法连接的代理。将仅本次执行的下载连接改用工作环境当前 HTTPS 代理，NeoGradle 插件及 NeoForge 依赖随后解析成功。
3. 系统起初仅有 Java 运行环境。补齐 Java 21 JDK，使用环境信任库恢复 Mojang 的 HTTPS 下载。发行包、依赖与运行环境缓存留在测试工作区。
4. 完整构建命令为 `./gradlew --console=plain --max-workers=3 clean build --stacktrace`。详细输出和失败尝试都在 `validation/`。

最终 JAR 的 SHA-256 为 `1737828dc5743b630145181fb2ce3c30c939816a7e88471ce6f434ba263eb3f4`。构建日志保留 Gradle 9.0 弃用提示，目标运行版本为 Gradle 8.14.3。
