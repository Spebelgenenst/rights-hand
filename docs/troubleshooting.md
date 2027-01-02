# Problems and limits

## Common questions

**Nothing happens at all.**
The mod only works on servers with WorldGuard that offer you `/rg`. Type `/rg i` yourself: if that does not work, the mod
cannot ask either. Also look whether the mod is on and whether your [server list](settings.md#servers) covers the server. If the
settings say "this server switched the mod off", the server does not want it.

**My main hand stays visible.**
By default only the off hand disappears. Set "Hands" to "Main hand" or "Both".

**My hand is gone although I may build.**
- As an operator or with a bypass permission: `/rg i` does not tell that. Turn the mod off with its key, or ask the server for
  the [plugin](server-plugin.md).
- If the region has a group as a member: enter your groups under "My permission groups".
- If somebody just added you: press "Check rights again".
- In adventure mode: that is "Hide hand in adventure".

**My hands stay visible in first person with Punchy!.**
See [Punchy](punchy.md).

**A part of my sword disappears during an attack, with Punchy! Lite.**
It reached the side of the other hand, see [Punchy! Lite](punchy.md#punchy-lite).

**Another player still has hands, or has none although they may build.**
See [Other players](other-players.md#only-if-it-is-certain).

**I see no overlay.**
Press H, it is off at first. A region appears after you were in it once.

**Everything is red.**
Either "Show in `__global__`" is on and the server forbids building outside of regions, or the server covers the whole world
with a normal region. Turn the setting off in the first case. In the second, use "Colors: Each region" or show only your
regions.

**A deleted or changed region is still there.**
It stays until the server confirms the change, which happens at the next check. Go there and press "Check rights again".

**A region is missing.**
Walk into it, or use [`/rightshand pull`](pull.md). Small plots between two checks can be missed. A shorter "Check distance" and
"Command pause" find them sooner.

**There is nothing on the maps, or there are no names.**
They follow the overlay, so press H. Names need Xaero's Minimap and the setting "Region names". Only explored parts of the map are
colored.

**The server complains about commands.**
Raise "Command pause" and "Check distance" if you lowered them. "Detection: Messages only" sends none. Some servers do not allow
automatic commands at all, so look at their rules.

**Too few frames per second.**
Choose a smaller overlay distance and set the grid to 0 %, above all with Iris.

**Something is wrong and stays wrong.**
Close the game and delete the files of that server in `config/rightshand/regions/`. The mod then asks everything again.

## Limits

On servers without the plugin:

- **Language:** the mod reads WorldGuard's standard English replies. A prefix in front, as from FastAsyncWorldEdit, is fine.
- **Polygon regions:** the server only tells the box around them. The overlay starts with the whole box and corrects the
  outline with every answer while you walk around.
- **Refused answers:** where the server refuses `/rg i`, only the spots where it was asked are marked.

Everywhere:

- **Networks:** if several servers share one address and their worlds have the same name, they also share what the maps
  remember.
- **Other claim plugins:** the mod only knows WorldGuard.
- While fading, enchanted items lose their glint.

Not tested so far: shader packs with Iris.

## Report a problem

Open an [issue](https://github.com/Spebelgenenst/rights-hand/issues) with

- the versions of Minecraft, the mod and your other mods,
- whether the server has the plugin,
- what you did, what happened and what should have happened,
- `logs/latest.log` if something crashed. Look through it first: it can contain your name, chat and server addresses.
