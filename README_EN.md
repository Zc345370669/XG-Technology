<p align="center"><img src="art/branding/xg-technology-512.png" width="128" height="128" alt="Official XG Technology emblem"></p>

# XG Technology · 瞎搞科技

[简体中文](README.md)

A Minecraft **1.21.1** mod for **NeoForge 21.1.235** and **Java 21**. This source tree is `v0.20.9-fusion-alpha`. The mod ID is `arglasses`.

Wear an AR monocle or binocular visor to use configurable holographic HUDs. Deploy a mechanical recon bird for a live feed and three-stage target identification. The 3D map records surveyed terrain and provides waypoints and an embedded bird feed.

## Build and install

```bash
./gradlew clean build --stacktrace
./gradlew test --stacktrace
```

Use `gradlew.bat` on Windows. Copy `build/libs/XGTechnology_v0.20.9-fusion-alpha.jar` to `mods/`. Use matching versions on the client and server.

| Default key | Action |
|---|---|
| F8 | Hologram map |
| O | Recon bird full-screen camera |
| M | Toggle the floating camera feed |
| Middle mouse / U | Command wheel / bird wheel |

[Crafting recipes](RECIPE_GUIDE.md) · [Camera guide](BIRD_CAMERA_GUIDE.md) · [Identification settings](ENTITY_IDENTIFICATION_GUIDE.md) · [Development](DEVELOPMENT.md) · [Changelog](CHANGELOG.md) · [Known issues](KNOWN_ISSUES.md)

[Noncommercial source-available license](LICENSE.txt) · [Copyright](COPYRIGHT.md) · [Third-party notices](THIRD_PARTY_NOTICES.md)
