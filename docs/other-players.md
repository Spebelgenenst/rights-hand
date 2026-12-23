# Other players

Other players lose their hands, too, while they may not build where they stand. What counts are **their** rights, not yours: an
owner in their own region keeps their hands, a visitor does not.

![Bob on the left is the owner of this region, the stranger on the right is not](images/others.png)

They look the way you do in third person, with the same opacity and the same choice of "Hands". With "Hide hand in adventure" it
also counts for everybody who is in adventure mode. "Other players too" in the [settings](settings.md#hands) turns all of it off.

## Only if it is certain

The mod compares the name of the player with the owners and members of the regions it knows. It never asks the server about
others. Whenever it is not sure, the hands stay:

- where the mod does not know the regions. Without the [server plugin](server-plugin.md) that is everywhere you have not been
  close to, with it only regions the server does not show you yet. [`/rightshand pull`](pull.md) helps,
- in regions with a group as owner or member, because the player could be in it,
- on servers with an old version of the plugin (before 1.2.0), in all regions that have owners or members,
- for NPCs, because they are no players.

## When it can be wrong

- **Operators and bypass permissions:** nothing tells who may build everywhere, so these players lose their hands in regions of
  others.
- **Other names:** if a plugin gives players another name, it does not fit to the owners and members anymore.
- **Regions you are not told about:** if a server [hides](server-plugin.md#what-servers-can-do) a plot inside of a city, or only
  shows visited regions, the owner of that plot looks like a visitor of the city.
