<img src="src/client/resources/assets/rightshand/icon.png" alt="" width="128">

# Rights Hand

Hides or fades your hand and the item in it wherever you have no WorldGuard rights, and in adventure mode.
An overlay tints the ground without rights red and your own regions green, with lines at the borders. It can also draw a grid
around whole regions, give every region its own color and show the names of regions.
It is a client mod: the server needs WorldGuard, but nothing extra from you. An
[optional server plugin](#optional-server-plugin) makes it exact.

Works with Minecraft 26.2, 26.3 and 26.4.1.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and the jar for your version into your `mods` folder:

   | Minecraft | |
   |---|---|
   | 26.2 | `rights-hand-1.7.0-mc26.2.jar` |
   | 26.3 and 26.4.1 | `rights-hand-1.7.0-mc26.3-26.4.1.jar` |

3. Optional: [Mod Menu](https://modrinth.com/mod/modmenu) adds a settings button to the mod list.

Press **K** in the game for the settings. **H** switches the overlay, which is off at first: everything, only other regions, only your regions,
off. Four more keys can be set in the controls menu: "Turn mod on/off", "Switch overlay colors", "Region names on/off" and
"Check rights again".

## Settings

First and third person each have their own:

| Setting | Default |
|---|---|
| Remove hand | on |
| Hand opacity | 50 % in first person, 0 % (gone) in third person |
| Remove item | on |
| Item opacity | 50 % |

Two buttons at the bottom replace all settings, also the server list and your groups:

- **Default** brings back the defaults from these tables. The overlay is off until you press H.
- **Info** shows what regions there are: each region in its own color with tint, line and grid (50 %), region names, and
  unlimited distance. Press H to show them.

| Overlay | Default | |
|---|---|---|
| Distance | 64 blocks | 16 to 256 blocks, fading out towards the end, or as far as your render distance |
| Show in `__global__` | off | Also marks land without a region where you have no rights there. Off marks only regions. Only for "Your rights" |
| Colors | Your rights | Or a color for each region, see [Colors](#colors) |
| Region names | off | Needs Xaero's Minimap, see [Region names](#region-names) |

| Other regions | Default | |
|---|---|---|
| Show other regions | off | Areas where you have no rights. Also with the H key |
| Tint opacity | 25 % | 0 % leaves only the line |
| Line opacity | 100 % | 0 % leaves only the tint |
| Grid opacity | 0 % | A grid around the whole region, see [Grid](#grid) |
| Red, green, blue | 255, 0, 0 | The color, with a preview next to it |

| Your regions | Default | |
|---|---|---|
| Show your regions | off | Regions where you are owner or member. Also with the H key |
| Tint opacity | 25 % | 0 % leaves only the line |
| Line opacity | 100 % | 0 % leaves only the tint |
| Grid opacity | 0 % | A grid around the whole region, see [Grid](#grid) |
| Red, green, blue | 0, 255, 0 | Where you have no rights inside of them, the other color wins |

| Xaero's maps | Default | Only there if one of the maps is installed |
|---|---|---|
| Show regions on maps | on | See [Maps](#maps) |
| Tint opacity | 25 % | |
| Line opacity | 100 % | |

| Servers | Default | |
|---|---|---|
| Servers | All servers | Or only the listed ones, or all except the listed ones |
| Add this server | | Puts the server you are on into the list, or takes it out |
| Server list | empty | Addresses with commas in between. `*.example.com` covers `example.com` and everything below it |

Where the mod is off because of the list, it sends no commands and shows no regions. Only "Hide hand in adventure" still
works there.

The overlay is built on a separate thread and then stays on the graphics card, so it costs hardly any frames. Hidden parts
are skipped, and from 128 blocks away the tint is a little simpler. Borders are exact everywhere. With Iris installed it is
drawn in a slower way, because shader packs replace the shaders of the game. If that costs too many frames, choose a smaller
distance.

| More settings | Default | |
|---|---|---|
| Hands | Off hand | Main hand, off hand or both. The main hand is the left one if you play left-handed |
| Hide hand in adventure | on | Also hides hand and item in adventure mode, even where you have rights and in singleplayer |
| Show message | on | Short text above the hotbar when your rights change |
| Show region name | off | The message also says the name of the region, and also appears when you enter another region |
| Fade duration | 200 ms | |
| Detection | Combined | `/rg i` and refusal messages, or only one of them |
| Required right | Build | Or only break, place or use |
| Command pause | 30 s | Average time between two automatic commands, up to 5 can follow each other faster |
| Check distance | 32 blocks | How far you walk through unknown land before the server is asked again |
| Recheck after | 120 min | When known areas are asked again. Up to 8 times as long while nothing changes |
| Message counts for | 60 s | How long a refusal hides the hand nearby |
| My permission groups | empty | See limits |
| Extra refusal texts | empty | For servers with their own "you can't build here" text |

## Colors

"Your rights" uses two colors: one where you have no rights, one for your regions.

"Each region" gives every region a color from its name, so it is the same for everybody and after every start. The colors
then say nothing about your rights. There are 21 of them, the ones Xaero's Minimap has for waypoints, so two regions can get
the same. The settings then have one section "Regions" with its own values, and the H key only switches all regions on and off. Land without a region has no color. Where regions lie on top of each other, the one with the higher priority
counts, then the smaller one. The maps follow this setting.

## Grid

The grid is a box around the whole region like the one of WorldEdit CUI: on the walls, the floor and the ceiling. It is
fainter behind blocks and ends at the overlay distance. Tint, line and grid can be mixed as you like, for other regions and
for yours. With Iris installed the grid is made of simpler lines that are not visible through blocks.

## Region names

With [Xaero's Minimap](https://modrinth.com/mod/xaeros-minimap) the name of each region floats in its middle as a waypoint.
The minimap and the world map show the first letter there. The names show up for the same regions as the overlay, and go away with it. They
have the color of the region, or in "Your rights" the waypoint color that is closest to yours. They do not appear in your
list of waypoints. How waypoints look and from how far you see them is set in Xaero's settings.

## How it finds out

The mod sends `/rg i` in the background and hides the replies. From them it stores the borders, priorities, parents,
members and build flags of each region and works out your rights the way WorldGuard does. The wilderness follows the
flags of the `__global__` region.

Known borders need no more commands and switch the hand at the exact block. They are kept in
`config/rightshand/regions/`. The server is only asked in places nobody asked about yet, and again after the recheck time,
even if you leave and join in between. While you stand still for a minute, fly past or watch as a spectator, nothing is asked.
The last known answer stays in use until a new one arrives, so a recheck never makes your hand flicker, and saved borders
count right after joining.

If the server says "you can't do that here", that counts too. Where it refuses to answer `/rg i`, you count as having no
rights. On servers that do not list `/rg` for you, the mod sends nothing.

## All regions at once

`/rightshand pull` fetches every region of the world you are in, so the overlay and the maps show them before you have been
there. Servers decide who may do that, for example with LuckPerms:

| Server | Permission | How long it takes |
|---|---|---|
| With the [plugin](#optional-server-plugin) 1.1.0 or newer | `rightshand.pull` | About a second in total |
| Without it | `worldguard.region.list` | About a second for each region, because servers kick players who send commands faster. `/rightshand stop` ends it early |

```
/lp user <player> permission set rightshand.pull true
```

Operators have both. Without the plugin the mod reads `/rg list`. Some servers only list your own regions, then you get
those. Afterwards the mod hardly asks anything while you walk around. The maps remember up to 20,000 regions per world from
the plugin.

## Maps

[Xaero's Minimap](https://modrinth.com/mod/xaeros-minimap) and [Xaero's World Map](https://modrinth.com/mod/xaeros-world-map)
show the same regions as the overlay in the same colors, and the H key switches them as well. Regions stay on the map when you
are far away. Point at one on the world map to see its name. If regions lie on top of each other at different heights, the map
shows the place with the most of them. Only explored parts of the map are colored.

## Touch Bar

On a MacBook with a Touch Bar, [MinecraftTouchBar](https://github.com/timi2506/MinecraftTouchBar) can show buttons of this
mod. It needs a version with the "Mod Controls" tab. Open its settings, go to that tab and click `+ Menu: Rights Hand` for
all of them, or add single ones:

| | |
|---|---|
| Rights | Shows whether you have rights where you stand, and the name of the region |
| Rights Hand | Turns the mod on and off |
| Overlay, Overlay colors, Region names, Check rights again | The same as the keys, and shows what is on. Region names need Xaero's Minimap |
| Fetch all regions | The same as `/rightshand pull`, tap again to stop |
| Settings | Opens the settings |

While all regions are fetched with commands, a ring on the right side of the Touch Bar shows how far it is. Tap it for a
button that stops it.

Both mods open their settings with **K** at first, so change one of the two in the controls menu.

## Optional server plugin

Servers can install the small plugin [Rights Hand for servers](https://github.com/Spebelgenenst/rights-hand-plugin)
next to WorldGuard, on Paper 26.3 or newer. The mod notices it by itself, there is nothing to set up. The settings then say "Detection (answered by
the server plugin)". With it:

- Operators, bypass permissions and permission groups are right.
- Regions show up in the overlay before you have been in them, polygons with their exact outline.
- Changes arrive within about a second, and the mod sends no commands.
- It does not matter which language or texts the server uses.

Servers can also hide single regions from the mod, and switch the mod off for the whole server or for some worlds. Then only
"Hide hand in adventure" still works, like with your own server list.

The plugin sends names, borders, flags and whether you are an owner or member, never the names of other players. The only
thing the mod sends to the plugin is that you want to have all regions. Without the plugin, or if it stops answering, everything works as described above.

## Limits

Except for the last three points, these only matter on servers without the [plugin](#optional-server-plugin).

- **Operators and bypass permissions:** `/rg i` does not tell that you may build everywhere, so your hand disappears in
  other people's regions. Turn the mod off with the key.
- **Regions with groups as members:** the server does not tell the client your groups. Enter them in the settings.
- **New land:** a region you have never been to is noticed after up to 32 blocks and 30 seconds. Small plots in between can
  be missed. `/rightshand pull` finds them all, or choose a shorter check distance and command pause.
- **Overlay:** it only shows areas the mod already knows, so a region appears after you were in it once. Where the server refuses `/rg i`, only the spots where it was asked are tinted.
  With "Messages only" it shows what was learned before.
- **Deleted or changed regions:** a region stays until the server confirms by its name that it is gone or different. That
  needs one more command, so it can take a moment.
- **Polygon regions:** the server only tells the box around them. The overlay starts with the whole box and corrects the
  outline with every answer while you walk around, so it is a guess that gets better.
- **Language:** it reads WorldGuard's standard English replies. A prefix in front, as from FastAsyncWorldEdit, is fine.
- **Server rules:** some servers do not allow automatic commands. "Messages only" sends none.
- **Networks:** if several servers share one address and their worlds have the same name, they also share what the maps
  remember.
- **Far away** the overlay only tints the surface, caves only nearby.
- While fading, enchanted items lose their glint. Armor always stays, also on arms that are gone.

## Build

Needs Java 25.

```
./gradlew build                 # build/26.3/libs/, for 26.3 and 26.4.1
./gradlew build -Pmc=26.4.1     # the same code against 26.4.1
./gradlew build -Pmc=26.2       # build/26.2/libs/, for 26.2
```

26.3 changed how the game draws, so 26.2 needs its own jar. What differs is in `src/client-26.2` and `src/client-26.3`,
everything else in `src/client`. For 26.2 the build also translates the names of packages that only moved.

`src/touchbar-api` has the part of the API of MinecraftTouchBar that this mod uses, written after its plugin guides, because
there is no version of it to download yet. It is only for compiling and not in the jar.

### Test against a real server

`ServerTest` joins a Paper server as `Tester` and checks detection and storage. **Use a throwaway server: the test
replaces blocks and changes flags.** It needs offline mode, no whitelist, WorldEdit, WorldGuard, a flat world named
`world` with the ground at y = -61, RCON with the password `test` on the server port + 10, and these regions
(all of full height):

| Region | x | z | |
|---|---|---|---|
| `mine` | 0 to 15 | -8 to 8 | owner `Tester` |
| `bobs` | 16 to 31 | -8 to 8 | owner `Bob` |
| `city` | 40 to 80 | -20 to 20 | owner `Bob` |
| `plot` | 50 to 59 | -8 to 8 | member `Tester`, parent `city`, priority 1 |
| `triangle` | | | polygon (100, -20), (130, -20), (100, 20), owner `Bob` |

Add `Tester` while they are online or by UUID. In offline mode WorldGuard otherwise stores the UUID of the lower case
name, which is a different player.

```
./gradlew runClientGameTest -PtestPort=25565
```

Add `-PtestPictures` for screenshots, `-PwithSodium` to test together with Sodium, and `-PwithMaps`
to test together with Xaero's maps. With the plugin on the server,
`-PtestPlugin=nearby` or `-PtestPlugin=visited` (the value from its config) tests that instead. Add
`-PtestPluginConfig=<path of its config.yml>` to test switching the mod off, too. It also needs the regions
`o_a` to `o_e` from `checkOverlaps`, a region of somebody else at x 5000 to 5015 and z 0 to 15, and for `visited` a player who has never been on the server.

`ServerRegionsTest` reads the same bytes that a test of the plugin expects it to write, so both have to change together.

## License

[GNU General Public License, version 3](LICENSE)
