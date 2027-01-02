# Development

## Build

Needs Java 25.

```
./gradlew build                 # build/26.3/libs/, for 26.3 and 26.4.1
./gradlew build -Pmc=26.4.1     # the same code against 26.4.1
./gradlew build -Pmc=26.2       # build/26.2/libs/, for 26.2
```

The build also runs the unit tests.

GitHub does the same for every pull request and for `main`. The jars are at the bottom of the run in the "Actions" tab.

## Release

1. Set `version` in `gradle.properties` and merge it.
2. Publish a release with a tag of the same version, like `v1.2.3`, and without files.
3. After a few minutes GitHub attaches the two jars, but only if all unit tests pass and the tag fits the version.

If something fails, the release stays without files. Fix it, then delete the release and its tag and publish it again. The game
tests do not run on GitHub.

## Minecraft versions

26.3 changed how the game draws, so 26.2 needs its own jar. One jar works for 26.3 and 26.4.1. It is compiled against 26.3.

| Folder | |
|---|---|
| `src/client` | Everything that is the same |
| `src/client-26.2`, `src/client-26.3` | What differs: a few mixins, `TintPipeline` and `FadingCollector` |
| `src/touchbar-api` | The part of the API of MinecraftTouchBar 1.0.0 that the mod uses. Only for compiling, not in the jar |

For 26.2 the build also translates the names of packages that only moved, and adapts the shaders. A new Minecraft version needs
an entry in `targets` in `build.gradle`, and the range in `processClientResources`.

## Code

Everything is in `dev.rightshand`.

| Package | |
|---|---|
| (none) | `RightsHandClient` connects everything: ticks, chat, keys, commands and the connection to the server. `OtherPlayers` decides who else loses their hands. `TouchBarPlugin` is only loaded by MinecraftTouchBar |
| `region` | The logic. It knows nothing about Minecraft, so unit tests can run it without the game |
| `config` | Settings, their screen, the server list and the files with regions |
| `render` | Hands and overlay. `PunchyHands` only uses the public API of Punchy, whose license forbids more. `PunchyLiteHands` fades whatever the game draws on the screen during the hands, never look into that mod |
| `map` | Xaero's maps. They are optional, and nothing may break without them |
| `mixin` | Changes to the game, and in `mixin.xaero` to the maps |

Good places to start in `region`:

| Class | |
|---|---|
| `RegionTracker` | Decides when to ask the server, and understands what comes back |
| `InfoParser` | Reads the replies to `/rg i` |
| `RegionMap` | The known regions of one world |
| `RightsCalculator` | WorldGuard's rules for priorities, parents, flags and groups |
| `RightsGrid`, `TopView` | Which blocks are marked, for the overlay and for the maps |
| `ServerRegions` | Reads what the server plugin sends |

## Together with the plugin

`ServerRegions` reads what the class `Messages` of the plugin writes. Its
[documentation](https://github.com/Spebelgenenst/rights-hand-plugin/blob/main/docs/protocol.md) describes the format. If it
changes, both have to change together and the channel needs a new number. `ServerRegionsTest` reads the same bytes that a test
of the plugin expects it to write.

## Translations

The texts are in `src/client/resources/assets/rightshand/lang/`, at the moment `en_us.json` and `de_de.json`. For another
language, copy `en_us.json` to its code and translate the values.

## Test against a real server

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

WorldGuard also has to know the name of `Bob`: `/rg info city` must show it instead of an unknown UUID. Otherwise the check for
other players fails, because nobody can tell who the owner is.

```
./gradlew runClientGameTest -PtestPort=25565
```

| Option | |
|---|---|
| `-Pmc=<version>` | The Minecraft version, which has to be the one of the server |
| `-PtestPictures` | Also takes screenshots, in `build/<version>/run/clientGameTest/screenshots`. `-PtestPictures=only-overlay`, `only-regions`, `only-others`, `only-settings` or, with Punchy or Punchy! Lite, `only-punchy` only runs that part |
| `-PwithSodium` | Together with Sodium |
| `-PwithMaps` | Together with Xaero's maps |
| `-PwithPunchy` | Together with Punchy!. `-PwithPunchy=<id>` takes another version, by its ID on Modrinth |
| `-PwithPunchyLite` | Together with Punchy! Lite |
| `-PsimpleOverlay` | Draws the overlay the way it is done with Iris |
| `-PtestPlugin=nearby` or `visited` | Tests the server plugin instead. The value is the one in its config |
| `-PtestPluginConfig=<path>` | Path of the plugin's `config.yml`, to test switching the mod off, too |

The tests of the plugin also need the regions `o_a` to `o_e` from `checkOverlaps`, a region of somebody else at x 5000 to 5015
and z 0 to 15, and for `visited` a player who has never been on the server.
