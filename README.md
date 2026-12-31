# System Client

[![GitHub Downloads](https://img.shields.io/github/downloads/daduncs/system/total?style=flat-square&color=8a2be2)](https://github.com/daduncs/system/releases)
[![GitHub Issues](https://img.shields.io/github/issues/daduncs/system?style=flat-square&color=8a2be2)](https://github.com/daduncs/system/issues)
[![License](https://img.shields.io/badge/license-GPL--3.0-8a2be2?style=flat-square)](https://www.gnu.org/licenses/gpl-3.0.en.html)

<a href="https://discord.gg/kP8Mj4BPXv"><img src="https://invidget.switchblade.xyz/kP8Mj4BPXv" alt="Discord Invite"/></a>

> **🌐 Full website here** [download.daduncs.cloud](https://download.daduncs.cloud)

---

## System b2.4 for Minecraft 1.21.11

System is an open-source Fabric client for Crystal PvP. Press **Right Shift** in game to open the menu, configure modules and edit your HUD.

| Component | Version |
| --- | --- |
| Minecraft | 1.21.11 |
| Java | 21 |
| Fabric Loader | 0.18.3 |
| Fabric API | 0.140.2+1.21.11 |

## Installation

1. Set up a [Fabric](https://fabricmc.net/use/installer/) instance for Minecraft 1.21.11 and install [Fabric API](https://modrinth.com/mod/fabric-api) for that version.
2. Download [system-mc1.21.11-b2.4.jar](https://github.com/daduncs/system/releases) and place it in the instance’s `mods` folder. Remove older System JARs from that instance first.
3. Launch the Fabric profile. Use separate instances for different Minecraft versions.

Fabric lists System Client as **Totem Tweaks b2.4**. It shares the ID `totemtweaks` with [Pathdos’s separate mod](https://modrinth.com/mod/cpvp). The two cannot be installed together.

## Using the SAO menu

1. In a world, press **Right Shift**. Under **Client**, open the **System** settings, set **Ui** to **SAO** and reopen the menu.
2. Click a category and then a module name to see its settings. The separate **On / Off** button switches the module. Press **Ctrl+F** to find a module across categories.
3. Use the mouse wheel over the list you want to scroll. Use **Back**, right-click or **Esc** to go up one level. **Close** returns to the game.

Choose **Client → System → Menu style** to switch back. Existing profiles keep their saved style until you choose a new one.

## Building from source

Set `JAVA_HOME` to JDK 21. From the project root, run the included Gradle wrapper.

| Platform | Command |
| --- | --- |
| Windows PowerShell | `.\gradlew.bat build` |
| macOS or Linux | `sh gradlew build` |

The build copies the release JAR to `out/system-mc1.21.11-b2.4.jar`. The bundled ONNX native libraries support Windows x64.

## Local data and network access

Profiles are stored in `systemconfigv2/` inside the game directory. Keep this folder private when sharing a build.

System checks GitHub for releases and can read the local Discord profile and fetch its avatar. The Windows media integration uses PowerShell. Artwork and lyrics lookups can send artist and track names to Deezer, Apple and LRCLIB.

AutoPearlPull uses UDP broadcasts. Puller mode accepts unauthenticated requests on the configured port. Only enable it on a trusted network.

## Issues and contributions

[Report a bug](https://github.com/daduncs/system/issues) with your Minecraft version, Fabric Loader version and steps to reproduce it. Remove personal information from logs before posting. For feature ideas and contributions, join [Discord](https://discord.gg/kP8Mj4BPXv).

Thanks to [yog1s](https://github.com/yog1x) for helping develop System.

## License and credits

System Client source code is available under the [GNU General Public License v3 or later](LICENSE). Third-party components and assets retain their own licenses. The [Totem Tweaks icon](https://github.com/eleqz/Totem-Tweaks/blob/main/src/main/resources/assets/totemtweaks/icon.png) is credited to Pathdos.

## Gameplay and trailer

[Gameplay](https://youtu.be/GkOxqo72qeg) · [Trailer](https://www.youtube.com/watch?v=Wdv_b5RYLt8)
