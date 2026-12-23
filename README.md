<img src="src/client/resources/assets/rightshand/icon.png" alt="" width="128">

# Rights Hand

Hides or fades your hand and the item in it wherever you have no WorldGuard rights, and in adventure mode.
An overlay tints the ground without rights red and your own regions green, with lines at the borders.
It is a client mod: the server needs WorldGuard, but nothing extra from you.

Works with Minecraft 26.3 and 26.4.1 (one jar for both).

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) for your Minecraft version.
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) and `rights-hand-1.4.1.jar` into your `mods` folder.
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

## Limits

- **Operators and bypass permissions:** `/rg i` does not tell that you may build everywhere, so your hand disappears in
  other people's regions. Turn the mod off with the key.
- **Regions with groups as members:** the server does not tell the client your groups. Enter them in the settings.
- **New land:** a region you have never been to is noticed after up to 4 blocks and about 2 seconds.
- **Overlay:** it only shows areas the mod already knows, so a region appears after you were in it once. Far away only the
  surface is tinted, caves only nearby. Where the server refuses `/rg i`, only the spots where it was asked are tinted.
  With "Messages only" it shows what was learned before.
- **Polygon regions:** the server only tells the box around them. The overlay starts with the whole box and corrects the
  outline with every answer while you walk around, so it is a guess that gets better.
- **Language:** it reads WorldGuard's standard English replies. A prefix in front, as from FastAsyncWorldEdit, is fine.
- **Server rules:** some servers do not allow automatic commands. "Messages only" sends none.
- While fading, enchanted items lose their glint, and the armor on the arm disappears with it.

## Build

Needs Java 25.

```
./gradlew build                 # build/26.3/libs/
./gradlew build -Pmc=26.4.1     # the same code against 26.4.1
```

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

Add `-PtestPictures` for screenshots, and `-PwithSodium` to test together with Sodium.

## License

[GNU General Public License, version 3](LICENSE)
