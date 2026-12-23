# Fetch all regions

```
/rightshand pull
```

This fetches every region of the world you are in, so the overlay and the maps show them before you have been there. Repeat it
in other worlds if you need them, too. The mod remembers what it fetched.

## Permissions

The server decides who may do that. Operators may.

| Server | Permission | How long it takes |
|---|---|---|
| With the [plugin](server-plugin.md) 1.1.0 or newer | `rightshand.pull` | About a second in total |
| Without it | `worldguard.region.list` and `/rg i` for other regions | About a second for each region |

With LuckPerms, for example:

```
/lp user <player> permission set rightshand.pull true
```

## Without the plugin

The mod reads `/rg list` and then looks up every region by its name. It sends about one command per second, because servers
kick players who send them faster. A text above the hotbar says how far it is.

- `/rightshand stop` ends it early. What was fetched until then stays.
- It also stops if you change the world.
- Some servers only list your own regions. Then you get those.
- Afterwards the mod hardly asks anything while you walk around.

## Messages

| Message | What to do |
|---|---|
| This server does not let you list its regions | Ask for the permission `worldguard.region.list` |
| You may not fetch all regions here | Ask for the permission `rightshand.pull` |
| The server plugin is too old for this | The server needs version 1.1.0 of the plugin |
| This server has no /rg command for you | The server has no WorldGuard, or hides the command from you |
| Rights Hand is off on this server | Your [server list](settings.md#servers) or the server switched the mod off |
| The server did not answer | Try again later. What was fetched stays |
