# 0.18.3 构建与载具验证

Java 21 下执行 `./gradlew clean build`。新增自动化任务 `./gradlew checkVehicles` 校验载具分类、数字有效性与布局兼容。源码中的载具类位于 `dev.arglasses.vehicle`，接管授权和渲染位于 `dev.arglasses.ui.VehicleHud`。实机联调需要另外安装卓越前线 0.8.9.2、其依赖以及可选 DNV 1.20。按 H 打开布局编辑器，在投影设置中进入 HUD 接管。
