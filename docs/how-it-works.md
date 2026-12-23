# How it works

This page is about servers without the [plugin](server-plugin.md). With it, the server simply tells the mod everything.

## Asking the server

The mod sends `/rg i` in the background, and `/rg i <region>` where several regions overlap. It reads the replies and hides
them from your chat. Replies to commands you type yourself stay visible, and the mod learns from them as well.

From the replies it stores the borders, priorities, parents, members and build flags of each region. With these it works out
your rights the way WorldGuard does: priorities, inheritance, flags for groups, `passthrough` and the `__global__` region for
land without a region.

## When it asks

Known borders need no more commands and switch your hand at the exact block. The server is only asked

- in places nobody asked about yet: after every 32 blocks through unknown land,
- again after the recheck time of 120 minutes, and up to 8 times later while nothing changes. That also counts if you leave
  and join in between,
- when you press "Check rights again".

On average that is at most one command every 30 seconds. Up to 5 can follow each other faster, for example where regions
overlap. All these numbers are [settings](settings.md#detection).

Nothing is asked while you stand still for a minute, fly past quickly or watch as a spectator, and never on servers that do
not offer you `/rg`.

The last known answer stays in use until a new one arrives. So a recheck never makes your hand flicker, and saved borders count
right after joining. A region stays until the server confirms by its name that it is gone or different.

## Refusals

If the server says "Hey! Sorry, but you can't … here." after you tried something, that counts too: your hand is hidden nearby
for a while. For servers with their own text, enter a part of it under "Extra refusal texts".

Where the server refuses to answer `/rg i`, you count as having no rights.

With "Detection: Messages only" the mod sends nothing at all and relies on refusals and on what it learned before.

## What it stores

Everything is in `config/rightshand/` in your game folder. Regions are in `regions/`, separately for each server address:

| File | |
|---|---|
| `config.json` | Your [settings](settings.md#the-settings-file) |
| `regions/<server>.json` | Regions from `/rg i`, with their owners and members |
| `regions/<server>.answers.json` | Where and when the server was asked |
| `regions/<server>.seen.json` | Regions from the server plugin, for the maps. Up to 20,000 per dimension |

To forget everything about a server, delete its three files while the game is closed.

## Other players

The owners and members in the replies also tell which [other players](other-players.md) have rights somewhere. This needs no
further commands.

## What it sends

- Without the plugin: `/rg i`, `/rg i <region>`, and `/rg list` if you use [`/rightshand pull`](pull.md). These are normal
  commands, so the server's log can show them.
- With the plugin: no commands. The mod only tells the plugin when you want to have all regions.
- Nothing to anybody else. The mod has no statistics and no update check.
