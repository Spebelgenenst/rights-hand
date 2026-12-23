# Settings

Press **K**, or use the button in Mod Menu. Every setting has a tooltip. Changes are saved when you close the screen.

![The settings screen](images/settings.png)

## Profiles

Two buttons at the bottom replace **all** settings, also your server list, groups and refusal texts:

- **Default** brings back the defaults from the tables below. The overlay is off until you press H.
- **Info** shows what regions there are instead of what you may do. It differs from the default in these points:

  | Setting | Info |
  |---|---|
  | Colors | Each region |
  | Grid opacity | 50 % |
  | Distance | Unlimited |
  | Region names | on |
  | Show region name | on |

  Here, too, regions show up after you press H.

## Hands

| Setting | Default | In the file | |
|---|---|---|---|
| Mod enabled | on | `enabled` | |
| Hands | Off hand | `hands` | Main hand, off hand or both. The main hand is the left one if you play left-handed |
| Hide hand in adventure | on | `hideInAdventure` | Also hides hand and item in adventure mode, even where you have rights and in singleplayer. The same for other players in adventure mode |
| Show message | on | `showNotice` | Short text above the hotbar when your rights change |
| Show region name | off | `showNames` | The message also says the name of the region, and also appears when you enter another region |
| Fade duration | 200 ms | `fadeMillis` | |

First and third person each have their own values, in the file under `firstPerson` and `thirdPerson`:

| Setting | First person | Third person | In the file | |
|---|---|---|---|---|
| Remove hand | on | on | `removeHand` | |
| Hand opacity | 50 % | 0 % | `handOpacity` | 0 % is completely gone |
| Remove item | on | on | `removeItem` | |
| Item opacity | 50 % | 50 % | `itemOpacity` | |

| Setting | Default | In the file | |
|---|---|---|---|
| Other players too | on | `otherPlayers` | [Other players](other-players.md) look the same while they have no rights where they stand |

Armor is never hidden.

## Overlay settings

What they look like is on the page [Overlay](overlay.md).

| Setting | Default | In the file | |
|---|---|---|---|
| Distance | 64 blocks | `overlayRange` | 16 to 256 blocks, or as far as your render distance ("Unlimited", `0`) |
| Show in `__global__` | off | `overlayGlobal` | Also marks [land without a region](overlay.md#land-without-a-region) |
| Colors | Your rights | `overlayColors` | Or [each region](overlay.md#colors) |
| Region names | off | `waypoints` | Needs Xaero's Minimap, see [Region names](maps.md#region-names) |

With "Your rights" there are two sections:

| Setting | Other regions | Your regions | In the file | |
|---|---|---|---|---|
| Show | off | off | `overlay`, `overlayOwn` | The H key switches these |
| Tint opacity | 25 % | 25 % | `overlayTint`, `ownTint` | 0 % leaves only the line |
| Line opacity | 100 % | 100 % | `overlayLine`, `ownLine` | 0 % leaves only the tint |
| Grid opacity | 0 % | 0 % | `overlayGrid`, `ownGrid` | See [Grid](overlay.md#grid) |
| Red, green, blue | 255, 0, 0 | 0, 255, 0 | `overlayColor`, `ownColor` | One number in the file: red × 65536 + green × 256 + blue |

With "Each region" there is one section for all of them. It keeps its own values:

| Setting | Default | In the file | |
|---|---|---|---|
| Show regions | on | `overlayRegions` | The H key switches this |
| Tint opacity | 25 % | `regionsTint` | |
| Line opacity | 100 % | `regionsLine` | |
| Grid opacity | 0 % | `regionsGrid` | |

## Xaero's maps

Only there if one of the maps is installed. See [Maps and names](maps.md).

| Setting | Default | In the file | |
|---|---|---|---|
| Show regions on maps | on | `maps` | |
| Tint opacity | 25 % | `mapTint` | |
| Line opacity | 100 % | `mapLine` | |

## Servers

| Setting | Default | In the file | |
|---|---|---|---|
| Servers | All servers | `serverMode` | Or only the listed ones, or all except the listed ones |
| Add this server | | | Puts the server you are on into the list, or takes it out |
| Server list | empty | `servers` | Addresses with commas in between |

- `play.example.com` covers that address on every port, `play.example.com:25570` only that port.
- `*` stands for any text. `*.example.com` covers `example.com` and everything below it.

Where the mod is off because of the list, it sends no commands and shows no regions. Only "Hide hand in adventure" still
works there.

## Detection

These matter most on servers without the [plugin](server-plugin.md). [How it works](how-it-works.md) explains them.

| Setting | Default | In the file | |
|---|---|---|---|
| Detection | Combined | `detection` | `/rg i` and refusal messages, or only one of them. "Messages only" sends nothing |
| Required right | Build | `right` | Which right you need to keep your hand. "Build" means that breaking or placing is enough. Or only break, place or use |
| Command pause | 30 s | `secondsBetweenCommands` | 1 to 30 s. Average time between two automatic commands, up to 5 can follow each other faster |
| Check distance | 32 blocks | `blocksBetweenChecks` | 1 to 32 blocks. How far you walk through unknown land before the server is asked again |
| Recheck after | 120 min | `minutesUntilRecheck` | 1 to 120 min. When known areas are asked again. Up to 8 times as long while nothing changes |
| Message counts for | 60 s | `denyMessageSeconds` | 5 to 300 s. How long a refusal hides the hand nearby |
| My permission groups | empty | `myGroups` | With commas in between, for example `vip, builder`. Needed for regions with groups as members |
| Extra refusal texts | empty | `denyMessages` | A part of your server's own "you can't build here" text. Separate several with `\|` |

## The settings file

All settings are in `config/rightshand/config.json` in your game folder. Modpacks can ship this file. The game reads it when
it starts, so edit it while the game is closed.

What is missing in the file gets its default, and numbers outside of the allowed range are corrected. If the file cannot be
read at all, the mod uses the defaults and says so in the log. Settings with a choice use these words:

| In the file | Words |
|---|---|
| `hands` | `MAIN`, `OFF` (off hand), `BOTH` |
| `overlayColors` | `RIGHTS`, `REGIONS` |
| `serverMode` | `ALL`, `ONLY`, `EXCEPT` |
| `detection` | `COMBINED`, `COMMAND`, `DENY_MESSAGES` |
| `right` | `BUILD`, `BREAK`, `PLACE`, `INTERACT` |
