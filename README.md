# SparBot for Minecraft 1.21.11 (beta)

A PvP sparring partner for your own worlds. It fights back like another player, with difficulty sliders from very slow to the edge of what a human body can do. It uses crystals, anchors, the mace with wind charges, the spear, elytra, TNT minecarts, shields and totems.

> **This is a beta.** So far it has only been tested with bots fighting each other and automatic checks, not by real players. Expect rough edges, and use a world you don't mind experimenting in. If something goes wrong, [open an issue](https://github.com/ch3ddarch33se/sparbot/issues).

| Minecraft | Loader | Branch | Status |
|---|---|---|---|
| 1.21.11 | Fabric | `1.21.11`, this page | beta |
| 1.8.9 | Forge | [`1.8.9`](https://github.com/ch3ddarch33se/sparbot/tree/1.8.9) | stable |

They are separate mods with different features, so what one page says does not always go for the other.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.19.5 or newer for Minecraft 1.21.11, and put [Fabric API](https://modrinth.com/mod/fabric-api) in your `mods` folder.
2. Download `sparbot-modern-2.0.0-beta.3+1.21.11.jar` from [the beta release](https://github.com/ch3ddarch33se/sparbot/releases/tag/v2.0.0-beta.3) and put it in the same folder.

## Use

Open a world of your own and press **K**, or type `/spar`.

| Command | What it does |
|---|---|
| `/spar` | Opens the menu |
| `/spar start` | Starts with your current settings |
| `/spar stop` | Ends the match and gives your items back |
| `/spar forget` | Makes the bot forget what it learned about you |

If K is already taken, change it under Options, Controls. Holding shift while clicking a menu button goes backward through its choices.

## Modes

- **Fight a bot**: you against it, in rounds.
- **Watch 2 bots**: Red against Blue. After each round it lists what each one did.
- **2v2 with a bot**: you and a teammate against two bots. There is no friendly fire.

## Kits

| Kit | What is in it |
|---|---|
| Sword | Diamond armor and a sword |
| Axe and shield | Sword, axe, shield, crossbow and bow |
| SMP | Netherite, shield, golden apples, pearls, potions, webs and a totem |
| Crystals | End crystals, obsidian, totems and pearls |
| Anchors | Respawn anchors, glowstone, totems and pearls |
| Mace | Mace, wind charges, sword, axe, shield and a water bucket |
| Spear | Spear, sword, axe and golden apples |
| Elytra | Elytra, rockets, mace, spear, wind charges and a water bucket |
| TNT minecarts | Rails, TNT minecarts, a Flame bow and totems |
| Potions | Splash healing, strength and speed |
| UHC | Bow, shield, lava, water, webs and golden apples |
| Everything | The modern items above at once |
| My items | The bot copies whatever you are carrying |

With any kit it also uses what else it has: a water bucket to break a fall, TNT with flint and steel, a fishing rod, harmful splash and lingering potions, webs and lava. Crystals go on any obsidian or bedrock in reach, not only what it placed. Beds are a weapon only in the Nether and the End, and anchors only outside the Nether.

Crystals and anchors do no damage on Peaceful. Set the difficulty to Normal or Hard.

## Settings

- **Difficulty**: 0 is a very slow person, 35 is average, 100 is the human limit. It changes reaction time, aim, movement, timing and how well items are used. The reaction times come from published numbers. The rest are estimates.
- **Ping**: separate sliders for you and for each bot. Yours really delays your connection to your own world.
- **FPS**: the frame rate the bot plays at. A low one makes it react a little later.
- **Endless arena**: on, you fight in an endless flat world. Off, you fight where you are standing.

## What it does with your world

- Your items, position, health and game mode come back when the match ends. A backup on disk brings them back after a crash too.
- Blocks changed near the fight are put back after every round, along with what was in chests.
- Between rounds you can look around and sort your items, but not move or hit.
- You earn no advancements during a match.

It is still meant for worlds you don't mind experimenting in.

## Fair play

- The bot is a normal player to the game. It has normal reach, takes normal knockback, can't hit through walls, and must have an item in its hand and its crosshair on the target.
- With a bow or crossbow and nothing else to fight with, it always shoots and keeps its distance.
- It swaps elytra and chestplate the way you do, with a right click from the hotbar.
- It learns: it keeps score of which ways of fighting work against you with each kit, and leans towards those.
- It does nothing on servers. It only runs in worlds hosted by your own game.

## Known limits

- If you open your world to LAN, others can't see the bot itself, but they can see its explosions, arrows and block changes.
- The endless arena follows overworld rules, so beds do nothing there.
- There is no custom kit editor. Use "My items" with whatever you want to practise.

## Build

Needs Java 25 to build. `./gradlew build` makes the 1.21.11 jar in `build/1.21.11/libs`. On Windows that is `gradlew.bat build`.

The code also builds for 26.3 and 26.4 with `-Pmc=26.3` or `-Pmc=26.4`. Those are tested less and have no downloads yet.

## License

Apache 2.0. If you use or share it, keep the `LICENSE` and `NOTICE` files, which credit [ch3ddarch33se](https://github.com/ch3ddarch33se), say what you changed, and link back to this page.
