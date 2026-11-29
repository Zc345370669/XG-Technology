<p align="center"><img src="art/branding/xg-technology-512.png" width="128" height="128" alt="瞎搞科技官方图标"></p>

# 瞎搞科技 · XG Technology

[English](README_EN.md)

适用于 **Minecraft 1.21.1 / NeoForge 21.1.235 / Java 21** 的科技模组。当前源码版本为 `v0.20.9-fusion-alpha`，模组 ID 为 `arglasses`。

- 左眼单片式和双眼式 AR 眼镜提供可配置的全息 HUD。
- 机械侦察鸟支持实时摄像头、全屏观察和三阶段敌我识别。默认仅持续显示敌对红框。
- 三维全息地图记录实际探索到的地形，支持航点和机械鸟实时画面。

## 构建与使用

```bash
./gradlew clean build --stacktrace
./gradlew test --stacktrace
```

在 Windows 上使用 `gradlew.bat`。把 `build/libs/XGTechnology_v0.20.9-fusion-alpha.jar` 放入游戏的 `mods/`。联机时在客户端与服务端使用相同版本。

| 默认按键 | 功能 |
|---|---|
| F8 | 全息地图 |
| O | 机械鸟全屏摄像头 |
| M | 显示或隐藏摄像头悬窗 |
| 鼠标中键 / U | 指令转盘 / 机械鸟子盘 |

[工作台配方](RECIPE_GUIDE.md) · [摄像头与飞行](BIRD_CAMERA_GUIDE.md) · [识别配置](ENTITY_IDENTIFICATION_GUIDE.md) · [开发文档](DEVELOPMENT.md) · [更新日志](CHANGELOG.md) · [已知问题](KNOWN_ISSUES.md)

[非商业源码可用许可证](LICENSE.txt) · [版权及署名](COPYRIGHT.md) · [第三方声明](THIRD_PARTY_NOTICES.md)
