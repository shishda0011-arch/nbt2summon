# NBT2Summon

**Minecraft 26.3.x · Fabric · client-side** · [Русская версия](README.md)

[![CurseForge](https://img.shields.io/badge/CurseForge-NBT2Summon-f16436)](https://www.curseforge.com/minecraft/mc-mods/nbt2summon)
[![Modrinth](https://img.shields.io/badge/Modrinth-NBT2Summon-1bd96a)](https://modrinth.com/mod/nbt2summon)
![Minecraft](https://img.shields.io/badge/Minecraft-26.3-62b47a)
![Loader](https://img.shields.io/badge/Loader-Fabric-e6bd5a)
![License](https://img.shields.io/badge/License-MIT-blue)

<img src="src/main/resources/assets/nbt2summon/icon.png" width="128" alt="NBT2Summon">

Look at a mob, player, NPC or block, run a command, and get ready-to-use `/summon`, `/setblock`, `/give` or `/npc` commands saved to a `.txt` or `.mcfunction` file. You can then paste them back into any world with one click.

You only install it on the client, and it works in singleplayer and on servers. If you have `/data` permission (OP), you get the full NBT. Without it, the mod uses everything the client can see.

## Download
- [GitHub Releases](https://github.com/shishda0011-arch/nbt2summon/releases) — a jar for every version.
s

- [CurseForge](https://www.curseforge.com/minecraft/mc-mods/nbt2summon)
- [Modrinth](https://modrinth.com/mod/nbt2summon)

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.19.0+ and [Fabric API](https://modrinth.com/mod/fabric-api).
2. Drop the jar into `mods`.
3. Java 25 is required. Mod Menu is optional.

Files are saved to `.minecraft/nbt2summon/`.

## Modes

| Command | What you get |
| --- | --- |
| `/nbt2summon` | **Basic**: equipment (all components), villager trades, name, and the NoAI / PersistenceRequired / Silent / Invulnerable flags, but only if they are on |
| `/nbt2summon extended` | Everything about the mob (attributes, effects, rotation, tags, custom data, trades, animal inventory), with internal data stripped out |
| `/nbt2summon trade` | A villager or trader with protective flags and level 99. Supports AntiVillagerLag |
| `/nbt2summon mob_chest` | Chests with the items of the mob and every passenger, a spawn egg for each entity in the stack, and a command block that summons the whole stack. Extra chests go in a row (`~ ~ ~`, `~1 ~ ~`, …) |
| `/nbt2summon give` | A `/give` command for every item of the mob, its passengers or the player |
| `/nbt2summon egg` | A spawn egg with the full NBT. For a stack, you also get a command block, because vanilla eggs don't spawn passengers |
| `/nbt2summon spawner` | A spawner that spawns this mob (passengers included), with every vanilla spawner setting |
| `/nbt2summon citizens` | `/npc` commands for the Citizens plugin: name, type, skin, equipment, holograms, glowing |
| `/nbt2summon block` | The block you look at, with all its NBT: chests, signs, lecterns, spawners… |
| `/nbt2summon area <radius>` | Every entity within 64 blocks, positioned relative to you |
| `/nbt2summon paste <file>` | Runs a saved file, one command every 2 ticks so the server doesn't kick you for spam. Needs cheats or OP |
| `/nbt2summon history [count]` | Recent files, with **Open** and **Paste** buttons |
| `/nbt2summon gui` or the **N** key | A window with every mode, flag and setting. If it doesn't fit on the screen (small window or large GUI scale), scroll it with the mouse wheel |

## Passenger stacks

- **Look at the bottom mob** to save the whole stack.
- **Look at a mob that's riding something** to save only that mob.
- **Add `+passengers`** to also save everything stacked on top of it, at any depth.

## Players and NPCs

In basic, extended, egg and spawner modes, a player turns into a **mannequin** (`minecraft:mannequin`) that keeps their skin, equipment and name. This also works for Citizens NPCs, both player-type and MANNEQUIN-type. The mod looks for the skin in the NPC's profile first, then in the player list.

**Citizens mode** writes `/npc create …`, `/npc skin -t …` and `/npc setequipment <slot> hand` for each item, plus holograms. The mod spots Citizens NPCs by their version 2 UUID. ⚠️ While these commands run, the item in your main hand is replaced.

## Spawner settings

Add any of these after the command, or fill in the fields in the window (they appear in spawner mode):

`delay:20 mindelay:200 maxdelay:800 count:4 maxnearby:6 range:16 spawnrange:4 blocklight:0-15 skylight:0-15`

Anything you leave out uses the vanilla default.

## Without OP

The mod remembers the contents of everything you open:

- chests (including double chests), barrels, shulker boxes, furnaces and hoppers;
- your ender chest;
- chest minecarts and chest boats;
- villager trades and horse inventories;
- player or NPC inventory windows (`/invsee`, `/npc inventory`), as long as you look at that player or NPC (up to 64 blocks away) while opening them.

Another player's full inventory isn't sent to the client, so without such a window you only get their visible equipment.

## Flags

You can use flags with every mode. `+flag` adds or enables, `-flag` removes or disables:

`noai silent invulnerable persistent glowing nogravity namevisible onground name equipment trades villager effects attributes health tags rotation passengers inventory owner plugins`

Other options: `format:txt|mcfunction|both`, `pos:rel|abs`, `+copy`.

Example: `/nbt2summon extended +noai +glowing -trades format:mcfunction pos:abs`

## Supported versions

Built for: 1.20.1, 1.21.1, 1.21.10, 1.21.11, 26.1, 26.2, 26.3.

Current downloads are on [CurseForge](https://www.curseforge.com/minecraft/mc-mods/nbt2summon) and [Modrinth](https://modrinth.com/mod/nbt2summon).

## Building from source

The source in this repository is the 26.3 version. You need JDK 25 and Gradle.

```
gradle build
```

Output: `build/libs/nbt2summon-26.3.x-4.2.0.jar`. The archive ships without a Gradle wrapper — use your installed Gradle or run `gradle wrapper`.

## How this was made

Part of the code and text was written with an AI assistant. The author set the goals, defined the behaviour, tested the mod in game and made the decisions. Remaining bugs are the author's — if something misbehaves, open an issue.

## License

MIT — see [LICENSE](LICENSE).
