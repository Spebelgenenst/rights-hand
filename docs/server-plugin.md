# Server plugin

Servers can install the small plugin [Rights Hand for servers](https://github.com/Spebelgenenst/rights-hand-plugin) next to
WorldGuard. The mod notices it by itself, so players have nothing to set up. The settings then say "Detection (answered by the
server plugin)".

| | Without the plugin | With it |
|---|---|---|
| Your rights | Worked out from `/rg i` | Exact |
| Operators, bypass permissions | Hand disappears although you may build | Right |
| Groups as members | You enter your groups | Right |
| [Other players](other-players.md) | Where you have been | Everywhere around you |
| Regions show up | After you were in them once | Before you get there, unless the server only wants to show visited ones |
| Polygons | A guess that gets better | Exact outline |
| Changes | After up to 2 hours, or when you check again | Within about a second |
| Commands sent | Few | None |
| Language of the server | English replies | Does not matter |

If the plugin stops answering, the mod goes on without it.

## What servers can do

- [Hide single regions](https://github.com/Spebelgenenst/rights-hand-plugin/blob/main/docs/hiding-regions.md) from the mod. It
  then behaves as if they were not there.
- [Switch the mod off](https://github.com/Spebelgenenst/rights-hand-plugin/blob/main/docs/configuration.md#switching-the-mod-off)
  for the whole server or for some worlds. Then only "Hide hand in adventure" still works.

## What it tells

The plugin sends names, borders and flags of regions, and like `/rg i` the names of their owners and members. The mod needs these for
[other players](other-players.md), and forgets them when you leave. The mod only sends one thing to it: that you want to have all regions.

## Versions

| Mod | Plugin | |
|---|---|---|
| 1.7.0 and newer | 1.2.0 | Everything works |
| 1.7.0 and newer | 1.1.0 | [Other players](other-players.md) keep their hands in most regions |
| 1.7.0 and newer | 1.0.0 | The same, and no region names and no `/rightshand pull` |
| 1.6.0 | 1.1.0 or newer | Everything version 1.6.0 can do |
| 1.6.0 | 1.0.0 | No region names, no `/rightshand pull` |
| 1.5.0 | any | No region names, no `/rightshand pull` |
| 1.4.1 | any | The mod does not know the plugin and uses `/rg i` |

The plugin is for Paper 26.3 and 26.4.1.
