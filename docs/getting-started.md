# Getting started

## What you need

| | |
|---|---|
| Minecraft | 26.2, 26.3 or 26.4.1 with [Fabric Loader](https://fabricmc.net/use/) 0.19.5 or newer |
| [Fabric API](https://modrinth.com/mod/fabric-api) | required |
| [Mod Menu](https://modrinth.com/mod/modmenu) | optional, adds a settings button to the mod list |
| [Xaero's Minimap](https://modrinth.com/mod/xaeros-minimap) | optional, for regions on the minimap and [region names](maps.md#region-names) |
| [Xaero's World Map](https://modrinth.com/mod/xaeros-world-map) | optional, for regions on the world map |
| The server | needs WorldGuard, and has to allow you `/rg i` |

## Install

1. Download the jar for your Minecraft version from the
   [releases](https://github.com/Spebelgenenst/rights-hand/releases). There is one for 26.2 and one for 26.3 and 26.4.1.
2. Put it into your `mods` folder together with Fabric API.
3. Start the game. To update, replace the old jar. Your settings and known regions stay.

## First steps

1. Join a server with WorldGuard, take something into your **off hand** and walk into a region where you may not build. After a
   moment the item and that hand fade, and a short text says that you have no rights.
2. Press **H**. The overlay marks the region red. Your own regions are green.
3. Press **K** and set "Hands" to "Main hand" or "Both" if you want that as well.

The mod learns regions as you visit them: each appears in the overlay after you were in it once. To see all of them right
away, use [`/rightshand pull`](pull.md), if the server lets you.

To look at regions rather than at your rights, press **K**, then "Info" at the bottom, then "Done", and then **H**.

![Third person: with rights on the left, both arms and the sword hidden on the right](images/hands.png)

## Keys

They are in the controls menu under "Rights Hand".

| Key | Default | |
|---|---|---|
| Open settings | K | |
| Switch overlay | H | Everything, only other regions, only your regions, off. With "Colors: Each region" only on and off |
| Turn mod on/off | not set | |
| Switch overlay colors | not set | Between "Your rights" and "Each region" |
| Region names on/off | not set | Needs Xaero's Minimap |
| Check rights again | not set | Asks the server again now, for example after somebody added you to a region |

## Commands

| Command | |
|---|---|
| `/rightshand pull` | [Fetches all regions](pull.md) of the world you are in |
| `/rightshand stop` | Stops that |
