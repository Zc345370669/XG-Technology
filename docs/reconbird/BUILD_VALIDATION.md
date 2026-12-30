# 编译验证现状

- 环境提供 Java 21 和 javac。
- 本环境没有检测到 Gradle 可执行文件、Gradle Wrapper 或 NeoForge 离线依赖缓存，因此无法运行 `gradle build` 或 `./gradlew build`。
- 纯 Java 状态机测试通过不等于整个模组通过编译。
- 下一步需安装 Gradle Wrapper（或提供可用 Gradle）及可访问的 NeoForge 21.1.235 依赖，然后运行 `gradlew build` 并修复 API 错误。
