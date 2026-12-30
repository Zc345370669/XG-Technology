# 构建验证

- Java 21：可用。
- 独立 javac 编译：通过。
- 五个独立回归测试：通过。
- Gradle Wrapper：尝试执行 `./gradlew --offline --console=plain --no-daemon verifyFlightRegression`，因无法解析 services.gradle.org、缺少已缓存 Gradle 8.14.3 发行包而失败。
- NeoForge clean build：未执行成功。
- Minecraft 实机测试：未执行。
- v0.24.0 JAR：未生成。

注意：`check` 集成逻辑已写入 build.gradle，但尚未经 Gradle 实际执行验证。
