<p align="center"><img src="art/branding/xg-technology-512.png" width="128" height="128" alt="瞎搞科技官方图标"></p>

# 瞎搞科技 · XG Technology

**v0.22.1-survey-alpha · 第 42 阶段 CP10 · Alpha 测试版 · 暂停开发**  
Minecraft 1.21.1 · NeoForge 21.1.235 · Java 21 · Mod ID `arglasses`

在 AR 眼镜上选择资源或目的地，沿着有方向箭头的全息道路前进。迷路时可以尝试沿探索记录返回，也可以搜索附近有支撑、连通的露天点。未知数据和危险提示都不保证可通行。

[English](README_EN.md) · [下载 CP10 测试版 JAR](https://github.com/Zc345370669/XG-Technology/raw/refs/heads/builds/release/XGTechnology_v0.22.1-survey-alpha.jar) · [验收结果和限制](CP10.md)

按一次 G 打开八向转盘，松开保持，再按关闭。机械鸟支持水平平移、独立升降、紧急制动及尾随视角。

## 安装与使用

备份存档，移走旧版，只安装 [builds 分支中的测试版 JAR](https://github.com/Zc345370669/XG-Technology/raw/refs/heads/builds/release/XGTechnology_v0.22.1-survey-alpha.jar)。不需要接入第三方武装或光影包。客户端和服务器应同时换成 CP10。网络协议为 fusion-12，早期同名 JAR 不能混装。

- [快速入门](docs/QUICK_START.md) · [配方图](docs/RECIPES.md) · [设备图鉴](docs/ITEMS.md) · [按键对照表](docs/KEYBINDS.md)
- [完整操作](docs/USER_GUIDE.md) · [配置与科技升级](docs/CONFIGURATION.md) · [常见问题](docs/FAQ.md)
- [工程结构](ARCHITECTURE.md) · [模块索引](MODULES.md) · [构建](DEVELOPMENT.md) · [变更记录](CHANGELOG.md) · [恢复开发](RESUME_DEVELOPMENT.md)

## 当前状态

开发暂停在 CP10。服务端和客户端已完成基础联机测试。YSM 原生库加载失败，四模组组合和复杂天然水域等场景仍未完整验证。此版本未正式封存。

## 本地构建

使用 Java 21。在项目根目录执行 `./gradlew build`，Windows 使用 `gradlew.bat build`。输出位于 `build/libs`。构建环境和限制见 [CP10 记录](CP10.md)。

版权与再分发以 [许可证](LICENSE.txt)、[基线条款](LICENSE-BASELINE.txt)、[资源许可](LICENSE-ASSETS.md)、[版权说明](COPYRIGHT.md)、[第三方声明](THIRD_PARTY_NOTICES.md) 和 licenses 目录为准。
