# 第 42 阶段 CP10 · 内部版

Gradle 8.14.3 离线 build 通过。复用 NeoForm 依赖，首次失败原因和复验条件详见验收记录。

[CP10 记录与验收限制](CP10.md)

---

# 第 42 阶段 CP9 · 内部版

Java 21.0.7、Gradle 8.14.3 离线构建通过。见 validation/cp9/build.log 与 jar-check.txt。

[中断恢复](CP9.md) · 验收范围与限制（历史交付包）

---

## 历史记录

# 第 39 阶段 · Checkpoint(8)

本轮以 Checkpoint(7) 为唯一源码基线。[本轮变更、验证矩阵与限制](CHECKPOINT_8.md) · 本轮证据（历史交付包）

## 以下为早期检查点记录

# 第 39 阶段增量构建报告

本轮基线为 Work_Checkpoint(5)。最新开发与验证说明见 [跨版本兼容检查点](HOST_COMPATIBILITY.md)。以下保留此前构建记录。

- 基线的 SHA256SUMS 全部通过。Minecraft 1.21.1、NeoForge 21.1.235、Java 21、Gradle 8.14.3 与 NeoGradle 7.1.38。
- JVM 与真实 NeoForm、JEI 19.27.0.350、EMI 1.1.24+1.21.1 使用环境缓存。Gradle 临时 init 脚本绑定上述本地依赖并复用 NeoForm 缓存产物。工程的发行依赖声明保留。
- 本轮编译和 GameTest 日志位于 validation/stage39-incremental/logs/。
- 定向测试命令为 ./gradlew --offline -PxgGameTestNamespaces=arglasses_incremental runGameTestServer。基线已通过且不受影响的全量检查按用户要求沿用。
- 发布包的 Mod ID 为 arglasses，版本为 0.20.13-fusion-alpha。仓储载荷更新为 fusion-11。

最终 Gradle 执行 `./gradlew build -x check --stacktrace`，退出码 0。跳过旧全量检查，定向 GameTest 单独执行并退出 0。可安装 JAR 又放入洁净的 NeoForge 21.1.235 正式服 mods 目录，成功启动并正常停止。之后修复仓储表单键盘事件并以图形客户端验收，另行修整按键标签后构建交付 JAR。最后两次改动只有客户端类和英文翻译。服务端逻辑沿用正式服实测。运行命令与输出见增量日志。

## 前一检查点记录

# 构建报告

唯一输入的 SHA-256 为 `185610846a512933894750b61f208fa1246dac2208521a383163867664f8a5c0`。完整解压后，输入 `SHA256SUMS` 中的所有条目通过验证。原始工程独立执行 `clean build` 后开始开发。

构建使用 Temurin Java 21.0.13.1、Gradle 8.14.3、NeoGradle 7.1.38、NeoForge 21.1.235 和 Minecraft 1.21.1。离线构建复用同版本生成的 NeoForm 用户开发产物、Minecraft 资源与固定版本 JEI/EMI 编译 API。临时 Gradle init 脚本仅供当前环境运行，工程仍使用原始依赖声明和 Wrapper。

本轮命令为 `bash gradlew clean build test runGameTestServer --stacktrace`，以及 `runClient` 和 `runServer`。环境用 `--offline` 和本地依赖适配脚本。运行阶段还直接把构建 JAR 放入 NeoForge 正式环境 `mods/`。各命令日志和退出状态见 `validation/stage39-restoration/logs/`。Gradle `test` 不能替代项目的 `check*` JavaExec 检查和 NeoForge GameTest。本轮保留并执行这三类路径。

恢复记录包括共享 Gradle 缓存占用、客户端首次启动的无障碍页面、并行进程的退出码 137、TaCZ 测试输入过早被宿主忽略。后续依次运行 Gradle 任务、关闭测试实例的首次引导、限制开发客户端内存，并等待停火后重发换弹输入。保留原始日志。
