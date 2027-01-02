# Punchy

[Punchy!](https://modrinth.com/mod/punchy-fpa) draws its own hands in first person. This mod hides or fades them as well, with the
same [settings](settings.md#hands) as always: hand and item separately, with their opacity, for main hand, off hand or both. The
animations of Punchy go on.

It needs Punchy! 3.2 or newer. With older versions, hands and items in first person stay visible.

## Good to know

- On a hidden or faded arm, Punchy also shows no armor, flames, frost or mud.
- **Chests, boats and minecarts cannot be faded**, because Punchy draws them in its own way. They stay fully visible until their
  opacity is 0 %.
- While an item is fading, Punchy's particles on it and the line of a fishing rod are missing.
- Punchy has a switch for each mod on its "Compatibility" tab. If "rightshand" is off there, the hands stay visible.

## Punchy! Lite

[Punchy! Lite](https://modrinth.com/mod/punchylite) works as well, with the same settings. Its hands and animations stay on screen the
whole time.

It offers no documented way for other mods to fade its hands, and its license forbids looking into it. So this mod fades whatever is
drawn as a hand in the finished picture. It recognizes an arm by its texture, and right and left by the side of the screen:

- This only matters if the two hands look different, for example with only the main hand hidden. While you attack, the tip of a sword
  can reach the side of the other hand. It is then treated like that hand for a moment.
- If your arm is fainter than the item it holds, you see the world through it and not the item behind it.
- Chests, boats and minecarts can be faded here.

With both installed, only the full Punchy! is active, and everything above this section applies.
