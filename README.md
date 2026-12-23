<img src="src/client/resources/assets/rightshand/icon.png" alt="" width="128">

# Rights Hand

Hides or fades your hand and the item in it wherever you have no WorldGuard rights, and in adventure mode.
An overlay tints the ground without rights red and your own regions green, with lines at the borders.
It is a client mod: the server needs WorldGuard, but nothing extra from you. An
[optional server plugin](#optional-server-plugin) makes it exact.

Works with Minecraft 26.2, 26.3 and 26.4.1.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and the jar for your version into your `mods` folder:

   | Minecraft | |
   |---|---|
   | 26.2 | `rights-hand-1.5.0-mc26.2.jar` |
   | 26.3 and 26.4.1 | `rights-hand-1.5.0-mc26.3-26.4.1.jar` |

3. Optional: [Mod Menu](https://modrinth.com/mod/modmenu) adds a settings button to the mod list.

Press **K** in the game for the settings. **H** switches the overlay: everything, only other regions, only your regions,
off. Two more keys, "Turn mod on/off" and "Check rights again", can be set in the controls menu.

## Settings

First and third person each have their own:

| Setting | Default |
|---|---|
| Remove hand | on |
| Hand opacity | 0 % (gone) |
| Remove item | on |
| Item opacity | 0 % (gone) |

"Reset" at the bottom brings back all defaults.

| Overlay | Default | |
|---|---|---|
| Distance | Unlimited | 16 to 256 blocks, fading out towards the end, or as far as your render distance |
| Show in adventure | on | Also shows the overlay in adventure mode |
| Tint opacity | 25 % | 0 % leaves only the line |
| Line opacity | 100 % | 0 % leaves only the tint |

| Other regions | Default | |
|---|---|---|
| Show other regions | on | Areas where you have no rights. Also with the H key |
| Red, green, blue | 255, 0, 0 | The color, with a preview next to it |

| Your regions | Default | |
|---|---|---|
| Show your regions | on | Regions where you are owner or member. Also with the H key |
| Red, green, blue | 48, 224, 80 | Where you have no rights inside of them, the other color wins |

The overlay is built on a separate thread and then stays on the graphics card, so it costs hardly any frames. Hidden parts
are skipped, and from 128 blocks away the tint is a little simpler. Borders are exact everywhere. With Iris installed it is
drawn in a slower way, because shader packs replace the shaders of the game. If that costs too many frames, choose a smaller
distance.

| More settings | Default | |
|---|---|---|
| Hands | Main hand | Main hand, off hand or both. The main hand is the left one if you play left-handed |
| Hide hand in adventure | on | Also hides hand and item in adventure mode, even where you have rights and in singleplayer |
| Show message | off | Short text above the hotbar when your rights change |
| Fade duration | 200 ms | |
| Detection | Combined | `/rg i` and refusal messages, or only one of them |
| Required right | Build | Or only break, place or use |
| Command pause | 2 s | Average time between two automatic commands, up to 5 can follow each other faster |
| Check distance | 4 blocks | How far you walk through unknown land before the server is asked again |
| Recheck after | 10 min | When known areas are asked again |
| Message counts for | 30 s | How long a refusal hides the hand nearby |
| My permission groups | empty | See limits |
| Extra refusal texts | empty | For servers with their own "you can't build here" text |

## How it finds out

The mod sends `/rg i` in the background and hides the replies. From them it stores the borders, priorities, parents,
members and build flags of each region and works out your rights the way WorldGuard does. The wilderness follows the
flags of the `__global__` region.

Known borders need no more commands and switch the hand at the exact block. They are kept in
`config/rightshand/regions/`, one file per server. The server is only asked in places nobody asked about yet, and again
after the recheck time. The last known answer stays in use until a new one arrives, so a recheck never makes your hand
flicker, and saved borders count right after joining.

If the server says "you can't do that here", that counts too. Where it refuses to answer `/rg i`, you count as having no
rights. On servers that do not list `/rg` for you, the mod sends nothing.

## Optional server plugin

Servers can install the small plugin [Rights Hand for servers](https://github.com/Spebelgenenst/rights-hand-plugin)
next to WorldGuard, on Paper 26.3 or newer. The mod notices it by itself, there is nothing to set up. The settings then say "Detection (answered by
the server plugin)". With it:

- Operators, bypass permissions and permission groups are right.
- Regions show up in the overlay before you have been in them, polygons with their exact outline.
- Changes arrive within about a second, and the mod sends no commands.
- It does not matter which language or texts the server uses.

The plugin only sends borders, flags and whether you are an owner or member, never names of regions or players. The mod
sends nothing to the plugin. Without the plugin, or if it stops answering, everything works as described above.

## Limits

Except for the last two points, these only matter on servers without the [plugin](#optional-server-plugin).

- **Operators and bypass permissions:** `/rg i` does not tell that you may build everywhere, so your hand disappears in
  other people's regions. Turn the mod off with the key.
- **Regions with groups as members:** the server does not tell the client your groups. Enter them in the settings.
- **New land:** a region you have never been to is noticed after up to 4 blocks and about 2 seconds.
- **Overlay:** it only shows areas the mod already knows, so a region appears after you were in it once. Where the server refuses `/rg i`, only the spots where it was asked are tinted.
  With "Messages only" it shows what was learned before.
- **Polygon regions:** the server only tells the box around them. The overlay starts with the whole box and corrects the
  outline with every answer while you walk around, so it is a guess that gets better.
- **Language:** it reads WorldGuard's standard English replies. A prefix in front, as from FastAsyncWorldEdit, is fine.
- **Server rules:** some servers do not allow automatic commands. "Messages only" sends none.
- **Far away** the overlay only tints the surface, caves only nearby.
- While fading, enchanted items lose their glint, and the armor on the arm disappears with it.

## Build

Needs Java 25.

```
./gradlew build                 # build/26.3/libs/, for 26.3 and 26.4.1
./gradlew build -Pmc=26.4.1     # the same code against 26.4.1
./gradlew build -Pmc=26.2       # build/26.2/libs/, for 26.2
```

26.3 changed how the game draws, so 26.2 needs its own jar. What differs is in `src/client-26.2` and `src/client-26.3`,
everything else in `src/client`. For 26.2 the build also translates the names of packages that only moved.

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

Add `-PtestPictures` for screenshots, and `-PwithSodium` to test together with Sodium. With the plugin on the server,
`-PtestPlugin=nearby` or `-PtestPlugin=visited` (the value from its config) tests that instead. It also needs the regions
`o_a` to `o_e` from `checkOverlaps`, and for `visited` a player who has never been on the server.

`ServerRegionsTest` reads the same bytes that a test of the plugin expects it to write, so both have to change together.

## License

[GNU General Public License, version 3](LICENSE)
