# cdp-Narrate

为 codPattern 房间添加解说席和赛事转播界面。解说可以跟随任一选手的第一人称视角，也可以在地图内自由观察。转播界面显示双方比分、选手头像与战绩、全图小地图、当前选手装备，以及击杀和连杀奖励播报。

## 安装

- Minecraft 1.20.1，Forge 47.4.0 至 48 之间，以及兼容的 codPattern 0.9.3b 和 TaCZ 1.1 或以上版本。
- 服务端和解说客户端将同一版本的 `cdp-Narrate` JAR 放入 `mods`。普通参赛玩家可直接加入，无需安装本模组。
- 可选安装 `cdp-Killstreak` 1.11.4 或以上版本，以显示选手的连杀奖励状态和使用播报。 [cdp-Killstreak](https://github.com/maerd110/cdp-killstreak)

## 使用

先加入房间，再点击「作为解说加入房间」。比赛开始后会自动切到选手视角。

| 默认操作 | 功能 |
| --- | --- |
| 右键 | 按上方头像顺序轮换全场选手，跨队接续 |
| `[` | 切到另一队的第一位选手 |
| `]` | 切换自由视角，再按一次返回选手视角 |
| `\` | 退出解说席 |

## 构建

使用 Java 17 和项目自带的 Gradle Wrapper。将 `codpatternJar` 指向整合包中与该模组兼容的 `codpattern-0.9.3b.jar`。

```powershell
.\gradlew.bat build "-PcodpatternJar=C:\path\to\codpattern-0.9.3b.jar"
```

Linux 和 macOS 可用 `./gradlew` 执行同一任务。构建产物位于 `build/libs/`。授权见 [GPL-3.0-only](LICENSE.txt)。
