# AR Recon Bird v0.63.0-alpha

Minecraft 1.21.1 · NeoForge 21.1.235 · Java 21 · Gradle 8.14.3 · NeoGradle 7.1.38

- Gradle 产物为 `build/libs/arreconbird-0.63.0-alpha.jar`。将该 JAR 放入客户端和服务端的 `mods` 目录。
- 开发构建使用 `./gradlew clean build`。Windows 使用 `gradlew.bat clean build`。开发启动入口为 `runClient` 和 `runServer`。
- 右键投掷机械鸟。普通右键切换跟随，持物潜行右键召回，空手潜行右键回收。刷怪蛋生成的无主机械鸟首次右键绑定主人。
- 按 V 进入或退出机械眼。按住 G 打开指令轮盘，选择 PATROL 打开巡航地图。
- 地图内右键拖动调整方位和俯仰，中键拖动平移，滚轮缩放。左键选择或拖动航点，Shift 加左键在已采样表面添加航点，Delete 删除选中航点。`Map settings` 调整显示。橙色代表有风险，紫色代表部分地形未知。
- v0.63 使用网络协议 3。主机、客户端和旁观者均应升级到本版。现有巡航 NBT 使用原有格式。

参阅 [中文变更记录](CHANGELOG_v0.63.0-alpha.md) 和交付包内的 `reports/`。
