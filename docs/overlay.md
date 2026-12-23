# Overlay

The overlay tints the ground and draws lines at the borders of regions. **H** switches it, and it is off at first. It works
in every game mode.

It only shows regions the mod already knows. Each appears after you were in it once, all of them after
[`/rightshand pull`](pull.md), or by themselves with the [server plugin](server-plugin.md).

## Colors

**Your rights** uses two colors: red where you have no rights, green for regions where you are owner or member. If you have no
rights inside one of your regions, red wins. You can change both colors.

**Each region** gives every region a color from its name. The colors then say nothing about your rights.

![The city in orange, a plot inside of it in black](images/colors.png)

- The color is the same for everybody and after every start.
- There are 21 colors, those Xaero's Minimap has for waypoints. So two regions can have the same one.
- Where regions lie on top of each other, the one with the higher priority counts, then the smaller one.

The [maps](maps.md) use the same colors.

## Tint, line and grid

You can mix these as you like by changing their opacity. At 0 % a part is not drawn at all.

### Grid

![Red and green grid boxes around two regions](images/grid.png)

The grid is a box around the whole region like the one of WorldEdit CUI: on the walls, the floor and the ceiling. It is
fainter behind blocks and ends at the overlay distance.

## Land without a region

WorldGuard calls the settings for land outside of all regions `__global__`. Some servers forbid building there. "Show in
`__global__`" decides whether that land is red as well:

![Off on the left: only regions are red. On on the right: everything around them, too](images/global.png)

It is off at first, only works with "Colors: Your rights", and also counts for the maps. Your hand does not depend on it: it
disappears wherever you have no rights.

## Distance and frame rate

The overlay fades out towards the end of its distance. With "Unlimited" it reaches as far as your render distance.

It is built on a separate thread and then stays on the graphics card, so it costs hardly any frames. Hidden parts are
skipped. Borders are exact everywhere, but far away only the surface is tinted, and caves only nearby.

**With Iris** the overlay is drawn in a slower way, because shader packs replace the shaders of the game. The grid then
consists of simpler lines that are not visible through blocks. If it costs too many frames, choose a smaller distance.
