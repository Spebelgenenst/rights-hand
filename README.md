<img src="src/client/resources/assets/rightshand/icon.png" alt="" width="128">

# Rights Hand

See where you may build. Your hand and the item in it disappear or fade wherever you have no WorldGuard rights, and an
overlay marks these areas and your own regions.

It is a client mod for Fabric: the server needs WorldGuard, but nothing extra from you. An
[optional server plugin](docs/server-plugin.md) makes it exact.

Works with Minecraft 26.2, 26.3 and 26.4.1.

![Your region in green, two regions without rights in red](docs/images/overlay.png)

## Features

- [Hides or fades](docs/settings.md#hands) hand and item, separately for first and third person
- The same for [other players](docs/other-players.md) who may not build where they stand
- [Overlay](docs/overlay.md) with tint, border lines and a grid
- Two colors for your rights, or [a color for each region](docs/overlay.md#colors)
- Regions and their names on [Xaero's Minimap and World Map](docs/maps.md)
- Works with the hands of [Punchy! and Punchy! Lite](docs/punchy.md)
- [Buttons on the Touch Bar](docs/touch-bar.md) of a MacBook
- [Remembers borders](docs/how-it-works.md), so it sends few commands and reacts at the exact block

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Download the jar for your version from the [releases](https://github.com/Spebelgenenst/rights-hand/releases):

   | Minecraft | |
   |---|---|
   | 26.2 | `rights-hand-1.9.0-mc26.2.jar` |
   | 26.3 and 26.4.1 | `rights-hand-1.9.0-mc26.3-26.4.1.jar` |

3. Put it into your `mods` folder together with [Fabric API](https://modrinth.com/mod/fabric-api).

In the game, **H** shows the overlay and **K** opens the settings. The next step is
[Getting started](docs/getting-started.md).

## Documentation

| | |
|---|---|
| [Getting started](docs/getting-started.md) | Install, first steps, keys and commands |
| [Settings](docs/settings.md) | Every setting, both profiles and the settings file |
| [Other players](docs/other-players.md) | When they lose their hands |
| [Overlay](docs/overlay.md) | Colors, grid, land without a region, frame rate |
| [Maps and names](docs/maps.md) | Xaero's Minimap and World Map |
| [Fetch all regions](docs/pull.md) | `/rightshand pull` and its permissions |
| [Punchy](docs/punchy.md) | Hiding the hands that Punchy! and Punchy! Lite draw |
| [Touch Bar](docs/touch-bar.md) | Buttons on a MacBook, with MinecraftTouchBar |
| [How it works](docs/how-it-works.md) | What the mod sends, stores and works out |
| [Server plugin](docs/server-plugin.md) | What the optional plugin changes |
| [Problems and limits](docs/troubleshooting.md) | When something looks wrong |
| [Development](docs/development.md) | Build, code and tests |

## License

[GNU General Public License, version 3](LICENSE)
