# SparBot

A PvP sparring partner for Minecraft 1.8.9. It moves, combos, takes knockback, uses items and bridges like another player, in your own world.

> **Use a throwaway world.** Starting a match replaces your whole inventory and does not give it back.

## Install

1. Install Forge for Minecraft 1.8.9 (built against 11.15.1.2318).
2. Download `sparbot-1.0.0.jar` from [Releases](https://github.com/ch3ddarch33se/sparbot/releases) and put it in your `mods` folder.

Forge is the only requirement. The mod does not change any game code, so it should get along with other mods.

## Use

Open a singleplayer world and press **K** or type `/spar`. The menu has the mode, the kit and the sliders. Sliders also work in the middle of a fight. You can change the key in Controls.

- **Fight a bot:** sliders for the bot's difficulty, ping and FPS, and for your own ping.
- **Watch 2 bots:** you spectate Red against Blue, each with its own difficulty, ping and FPS. The screen shows live numbers and what each bot is doing, and after every round what to copy and what to avoid.

Commands do the same: `/spar start 70 classic`, `/spar watch bow`, `/spar ping 80`, `/spar botping 120`, `/spar fps 60`, `/spar cps 11 9 7`, `/spar cps auto`, `/spar stop`.

It works with cheats off. If you open your world to LAN, only you can see the bots, even if your friends have the mod too. They can still see you, the blocks the bots place and hear the hits.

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
- the bow is fully drawn unless you rush it, and arrows are normal arrows
- it takes the same knockback, fall damage and hunger as you
- it bridges backwards, sneaking at the edge and looking at the block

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

Nobody dies in a match: the round resets and blocks placed during it are removed. Blocks you break are not put back.

## Servers

SparBot does nothing on multiplayer servers. The bot runs inside your own world, so on someone else's server there is no bot and no command.

## Build

Needs JDK 17 to run Gradle and JDK 8 to compile.

    ./gradlew build

The jar is in `build/libs`. Use the one without `-dev`.

## Credit

SparBot is by [ch3ddarch33se](https://github.com/ch3ddarch33se). You can use, change and share it, as long as you give credit: keep the `LICENSE` and `NOTICE` files, say what you changed, and link back to this page. This is required by the [Apache 2.0 license](LICENSE).

If you show it in a video, a link is appreciated.
