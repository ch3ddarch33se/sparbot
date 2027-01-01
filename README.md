# SparBot

PvP sparring bots for Minecraft 1.8.9 (Forge). Fight one, team up with one in a 2v2, or watch two spar. They move, combo, take knockback, bridge and use any kit like another player, and learn how you play. Everything happens in your own world.

> **Use a throwaway world.** Starting a match replaces your whole inventory and does not give it back.

| Minecraft | Loader | Branch | Status |
| --- | --- | --- | --- |
| 1.8.9 | Forge | `1.8.9`, this page | stable |
| 1.21.11 | Fabric | [`1.21.11`](https://github.com/ch3ddarch33se/sparbot/tree/1.21.11) | beta |

They are separate mods with different features. Everything below is about the 1.8.9 one.

## Install

1. Install Forge for Minecraft 1.8.9 (built against 11.15.1.2318).
2. Download `sparbot-1.2.1.jar` from [the latest 1.8.9 release](https://github.com/ch3ddarch33se/sparbot/releases/latest) and put it in your `mods` folder.

Forge is the only requirement. The mod does not change any game code, so it should get along with other mods.

## Use

Open a singleplayer world and press **K** or type `/spar`. The menu has the mode, the kit and the sliders. Sliders also work in the middle of a fight. You can change the key in Controls. Shift-click the mode or the kit to go through the options backwards.

- **Fight a bot:** sliders for the bot's difficulty, ping and FPS, and for your own ping.
- **Watch 2 bots:** you spectate Red against Blue, each with its own difficulty, ping and FPS. The screen shows live numbers and what each bot is doing, and after every round what to copy and what to avoid.
- **2v2 with a bot:** you and a bot teammate against two bots. Teammates can't hurt each other. If you go down you spectate until one side is out. **Settings for** picks which of the three bots the sliders change.

Commands do the same: `/spar start 70 classic`, `/spar watch bow`, `/spar 2v2 classic`, `/spar ping 80`, `/spar botping 120`, `/spar fps 60`, `/spar cps 11 9 7`, `/spar cps auto`, `/spar arena on`, `/spar hide on`, `/spar forget`, `/spar stop`. For the difficulty you can also say `slowest`, `easy`, `average`, `hard`, `insane` or `limit`.

The sliders and options go back to normal when you restart the game. Your custom kit and what the bot learned are kept.

It works with cheats off. If you open your world to LAN, only you can see the bots, even if your friends have the mod too. They can still see you, the blocks you both place, and hear the hits, unless you turn on Hide fight.

### It learns how you play

The bot has no fixed rules like "use the bow from this far". It has a set of tactics: run in, zigzag in, wait for you, use the rod, shoot, go around, go over, or fight from lower or higher ground. It goes into each round with a plan, scores it by the hits given and taken, and leans towards what beats you. Old rounds slowly fade, so it keeps up when you change. When it settles on something new, it tells you in chat.

It remembers you between fights and between games. **Forget how I play** or `/spar forget` starts over.

Measured with bots at level 60 against opponents that always do the same thing, with learning and with learning switched off:

| Opponent | Rounds won, learning | Rounds won, not learning |
| --- | --- | --- |
| Waits behind a wall, rounds 11 to 20 | 103 of 111 | 26 of 160 |
| Shoots its bow all the time, after round 40 | 356 of 479 | 208 of 333 |
| Rushes, on ground with ledges, after round 40 | 268 of 396 | 332 of 684 |

It learns the wall within about 10 rounds. The other two take longer. Real players change what they do, so expect it to be less clear against you.

One thing it does not have to learn: with a bow, arrows and no real melee weapon, like in the bow kit, it always shoots. It keeps its distance, strafes and dodges your arrows, and only punches when it is out of arrows or climbing out of a hole next to you.

### It plays any kit

Give it any items and it uses the ones that do something in a fight. It has to do it like you: item in its hotbar, crosshair on the block, normal reach, and a pause to refill from its inventory. Before "Fight!" it puts on its best armor and sorts its hotbar.

| Items | What it does |
| --- | --- |
| Swords, tools, armor | fights with whatever hits hardest, digs with the right tool, puts on spares when something breaks |
| Potions | takes good ones when they help, throws bad ones at you, never drinks bad ones |
| Food, golden apples, cake, milk | eats when hurt or hungry, clears poison and other bad effects |
| Bow, rod, snowballs, eggs, pearls | shoots, knocks you back, closes long gaps, saves itself from the void with a pearl |
| Lava, flint and steel, fire charges, cobwebs, cactus | puts them under or next to you when it has a free moment |
| TNT | lights it by hand, or with a lever, button, redstone torch or redstone block, then backs off |
| Water bucket | puts out fire, breaks falls, takes the water back |
| Blocks, slabs, fences, doors, ladders, vines | bridges, climbs, takes cover |
| Beds | blows them up in the Nether and the End, where they explode |
| Hostile mob eggs | spawns them on you |

It learns which of these tricks work on you, like the rest, so it stops doing the ones that don't. Things that do nothing by themselves in a fight are left alone: flowers, dyes, ingots, books, music discs, rails, peaceful mob eggs, and also armor stands, boats, minecarts and fireworks. It does not craft, enchant, or build machines or withers.

Tested with every item in the game, each colour and kind. With pearls and splash potions, a level 60 bot using tricks beat the same bot without them 440 rounds to 228. With lava, flint and steel and cobwebs it was 295 to 275.

### Endless arena

**On:** you fight in an endless flat world with nothing in the way, always at noon, with no mobs or weather. It is a separate world, so nothing you built is touched, and stopping puts you back where you were. It is cleaned after every round and never saved.

**Off:** you fight where you stand, in whatever terrain is there. If there is no open ground to start on, like in water or on a cliff, that fight moves to the endless arena and tells you so.

### Hide fight

Nobody else in your world sees or hears you, your projectiles, or blocks changed by the fight, and mobs ignore both of you. When you stop, everyone sees you again, and any blocks that really did change. It applies from the next start.

The others still see your name in the tab list. Blocks they can't see are still solid, so they can bump into them. In the arena you are alone anyway.

### Between rounds

From the end of a round until "Fight!" nobody can move, hit, use or place anything. You can look around and sort your new kit, and it stays sorted for that round.

### Rods, snowballs and eggs

Singleplayer ignores hits of 0 damage on players, so rods do nothing. 1.8 servers let them through, so in a match they do too: no damage, but normal 1.8 knockback. Hypixel does not publish its own numbers, so its rods may feel a little different.

### Difficulty

0 to 100. The default is 35, called **average**.

| | 0, slowest | 35, average | 100, human limit | Based on |
| --- | --- | --- | --- | --- |
| Reaction | 400 ms | 250 ms | 100 ms | [231 ms average in a study of 1,469 people](https://www.frontiersin.org/journals/human-neuroscience/articles/10.3389/fnhum.2015.00131/full), which also notes averages up to almost 400 ms in other studies; 100 to 120 ms is the [often quoted fastest](https://www.pubnub.com/blog/how-fast-is-realtime-human-perception-and-technology/amp/) |
| Clicks a second | 3 | 6 | 12 | [about 5 taps a second for people aged 50 to 70](https://www.frontiersin.org/journals/human-neuroscience/articles/10.3389/fnhum.2024.1427336/full); click test sites give 4 to 7 for normal clicking. 12 is not the human limit, see below |
| Fastest turn | 200°/s | 500°/s | 1800°/s | estimate |
| Aim, prediction, sprint resets, item use, bridging | poor | okay | nearly perfect | estimate |

At every level:

- reach is never more than the normal 3 blocks, and never through blocks
- the bow is always fully drawn, unless you rush a bot that also has a melee weapon, and arrows are normal arrows
- it takes the same knockback, fall damage and hunger as you
- it bridges backwards, sneaking at the edge and looking at the block
- stuck in a hole, it looks for a way to walk out, then pillars up if it has blocks, then digs steps, at normal digging speed. What it digs is put back after the round

Click speed levels off at 12 on purpose. A player can only take a full hit about twice a second, so good players win with combos, sprint resets, spacing and aim. In a test, a level 100 bot at 8 CPS out-hit an average bot at 18 CPS by 135 to 36.

### Click speed

Each bot has a CPS dropdown. Normally the difficulty decides the click speed. Tick **Custom CPS** to set it yourself with three sliders, up to 25, about the best butterfly clicking:

- **Burst max:** the first second and a half of clicking
- **Regular PvP:** normal fighting
- **Long fight low:** it tires after 10 seconds of clicking and is down to this after 20

It recovers when it stops clicking, twice as fast as it tired.

Custom starts at 11 / 9 / 7, about an average 1.8.9 player. Hypixel players mostly report [7 to 9 with normal clicking](https://hypixel.net/threads/is-8cps-average-in-bed-wars.3348302/), with peaks around 11, and in [one poll](https://hypixel.net/threads/poll-do-you-click-over-10-cps-in-bedwars-lmb.3669943/) 45% said they click over 10. The 7 is an estimate: one click test site's typical score is [about 18% lower over 60 seconds than over 5](https://miniwebtool.com/cps-test/). The timings are estimates too.

### Ping and FPS

Ping goes up to 500 ms for each side. Yours delays everything between your game and your world, like a real connection. The bot's makes it see you late and take its knockback late.

The bot's FPS goes from 5 to 240. Low FPS makes it see you late, and under 20 you also jump from place to place on its screen. The game runs at 20 ticks a second, so 60 and 240 are almost the same.

All of it adds up: a level 100 bot with 100 ms ping reacts after about 200 ms. With high ping or very low FPS a bot can hit you where you just were, as a laggy player can.

### Kits

| Kit | What it is |
| --- | --- |
| mirror | the bot copies whatever you are holding and wearing |
| classic | iron armor, sword, rod and bow |
| op | enchanted diamond gear and golden apples |
| bow | bows only |
| pots | diamond gear and splash healing |
| bedwars | iron sword, wool, golden apples; the bot bridges to you |
| sumo | no damage, first out of the ring loses |
| boxing | no damage, first to 100 hits |
| combo | very short hit delay and Speed II |
| custom | your own: click **Edit custom kit** and pick from every item, or copy your inventory. Click an item with an enchanted book to enchant it, and scroll over a stack to change its size |

Nobody dies in a match: the round resets and blocks placed during it are removed. Blocks you break are not put back.

If the kit has lava, water, fire, TNT, beds, falling blocks or mob eggs, the ground near the fighters is remembered and put back after every round, and mobs and drops from the fight are removed. Explosions leave chests and other blocks with something inside alone.

## Servers

SparBot does nothing on multiplayer servers. The bot runs inside your own world, so on someone else's server there is no bot and no command.

## Build

Needs JDK 17 to run Gradle and JDK 8 to compile.

    ./gradlew build

On Windows that is `gradlew.bat build`.

The jar is in `build/libs`. Use the one without `-dev`.

## Credit

SparBot is by [ch3ddarch33se](https://github.com/ch3ddarch33se). You can use, change and share it, as long as you give credit: keep the `LICENSE` and `NOTICE` files, say what you changed, and link back to this page. This is required by the [Apache 2.0 license](LICENSE).

If you show it in a video, a link is appreciated.
