# Vystorm Insomnia

Staying awake makes each player tired. Real sleep reduces fatigue and sleep debt; ignoring them brings hallucinations, brief microsleeps and personal hostile encounters. Rested players receive a small XP, hunger and regeneration bonus. The Dream Realm turns a rest stop into a bounded exploration trip with puzzles, combat and safely stored loot.

## Shared dreams (0.28.0)

In the dream, `/dream invite <player>` asks another dreamer to join you. Companions see and fight your Nightmare Keep wardens together with you; their kills count for your waves. Up to 3 companions; `/dream leave` or waking up ends it.

## The Shattered Dream campaign (0.26.0)

`/dream quest start` starts or resumes a saved, non-repeatable story across the existing Dream Realm dungeons. Complete the Crystal Vault to recover a lost guardian's memory, then choose `mercy` or `courage`. That choice sends you to the Cloud Ruins or Nightmare Keep. After completing it, choose `restore` or `master` and finish the remaining dungeon. Your two decisions lead to one of four permanent endings: Guardian of Dawn, Star Wanderer, Dream Liberator or Sovereign of Twilight.

`/dream quest status` displays the current chapter, required dungeon or ending. `/dream quest pause` pauses progression without erasing it; `start` resumes it. Ordinary dungeon exploration and loot still work while the campaign is paused. Only actual completed puzzles, waypoint routes and owned combat waves advance the corresponding active chapter. Choices cannot skip chapters or rewrite a finished ending.

`insomnia.dream.quest` defaults to true. `dream.quests.enabled` controls the campaign; `dream.quests.rewards.<ending>` defines each ending's item rewards. Player progress is stored through Core VersionedStore in `data/dream-quests.json`, independently of temporary dream visits. Waking, reconnecting and restarting retain chapters and choices. The completed state is saved before its one-time Core RewardPouch credit; its permanent per-player receipt prevents repeated status commands or restarts from awarding it again. Use `/dreamloot` outside the dream to claim as many pending entries as fit. The campaign reuses the existing dream world, visit snapshots, reward pouch and master runtime task. Story text, choices and help are available in all seven languages.

## Existing gameplay

- **Fatigue and sleep debt:** separate values from 0–100, with five stages at 0/20/40/60/80. With the defaults each stage takes about 6 h 40 min of normal play; `fatigue.slowdown` sets the whole pace in one value (1.0 = the pace up to 0.32.0, 2.5 = default, 3.0 = three times as long). Sprinting, swimming, mining and combat increase the active fatigue rate. The highest active multiplier applies, rather than multiplying all activities together.
- **Actual-time sleep:** falling asleep, light sleep and deep sleep normally take about a minute. A partial rest reduces fatigue and debt; full deep sleep clears them and grants Rested. Roofs, lighting, nearby monsters, weather and furnishings influence sleep quality.
- **Bedrooms and campfire rest:** six furnishing categories contribute comfort. Campfires provide bounded emergency fatigue relief after settling nearby; they do not repay sleep debt or grant Rested.
- **Sleep choices and acceleration:** choose a wake-up time, enter a dream or get up through a dialog or clickable chat. Night acceleration starts when the world’s required sleeping percentage is reached. Daytime acceleration is a separate setup choice; individual wake times, disabled worlds and gamerules remain respected. Bedrock/Floodgate and older servers receive the chat fallback.
- **Stimulants:** coffee (craft a honey bottle with cocoa beans on new installations) and configurable energy drinks temporarily suppress visible fatigue. Repeated use increases tolerance and the later crash; underlying sleep debt remains. Status shows remaining duration and the expected crash.
- **Personal hallucinations and nodding off:** only the tired player sees or hears them, and they grow with the stage (see "Hallucinations" below). During a microsleep a protected equipment mirror remains as an ArmorStand body; damage wakes and hurts its owner. Game mode, flight and visibility are restored on exit or recovery.
- **Personal mobs and loot:** three fatigue-dependent tiers, owner-only targeting, damage and drop pickup, cleanup on sleep/disconnect and a bounded Echo Shard reward window. Other players cannot farm someone else's encounter.
- **Dream Realm:** seeded floating terrain with five biomes, upper islands, vegetation, rocks, trails and three dungeons. Cloud Ruins use waypoints, Crystal Vault uses a sequence puzzle, and Nightmare Keep uses owned enemy waves. The world is finite and deliberately separate from WorldForge terrain generation.
- **Safe dream visits:** Core persists the player's entry snapshot, isolates the visit inventory and returns the player through `/wake`. Dungeon loot enters the existing durable reward pouch. Dreams provide recovery for actual time spent, without a full Rested bonus.
- **Menus and history:** personal status, up to 24 session history entries in pages, trigger explanations, a player-menu entry, a HUD and an administrator overview with targeted actions. Persistent personal settings control sleep prompts and sleep-debt reminders.

## Hallucinations (0.33.0)

The world gets strange before it gets hard, and nothing interrupts building. Calm rules for every effect: at most one per window (Tired 10 min, Exhausted 4 min, Overtired 2 min, Sleep deprivation 1 min), never the same twice in a row, none within 2 minutes after joining or waking, none in combat, and none while the player placed or broke a block, has a container open or typed (chat, command, sign, book) in the last 5 seconds. The first effect of every stage is a gentle one.

| Effect (switch `hallucinations.effects.<id>`) | From | What the player notices | Counter |
|---|---|---|---|
| Yawning (`yawn`) | Tired | a sleepy breath (see Sounds) | - |
| Heavy eyelids (`heavy_eyelids`) | Tired | after 15 s standing still the view dims in one or two soft pulses; from Overtired with a yawn first | move; coffee stops it |
| Whispers (`whispers`) | Exhausted | quiet whispers 6-10 blocks to one side (see Sounds) | turn towards them; company halves them |
| Afterimages (`afterimage`) | Exhausted | 1-3 ghost blocks (flower, torch, mushroom) at the edge of view for up to 6 s, sent to that player only through Vystorm Core's block view; only in empty air on solid ground, never with collision. When another plugin holds the player's block view, a faint smoke puff at the spot instead | look at them, walk close |
| The Watcher (`watcher`) | Exhausted, rare | a dark figure 24-40 blocks away in a dark spot (light 7 or less); once per awake cycle while Exhausted, at most once an hour later | look at it for 2 s or walk towards it |
| Nodding off (`nodding_off`) | Overtired | "Your eyes are heavy... move or you will nod off"; staying idle 5 s gives a one-second darkness blink. From `microsleep.min_fatigue` (80) the same warning leads to the short microsleep | move; coffee |
| Door, shadow (`door`, `shadow`) | Exhausted | a closing door, a puff of shadow | - |
| Off by default since 0.33.0: `footsteps`, `creeper`, `darkness`, `blindness`, `sight_loss` | Exhausted | the hard effects of 0.32.0; switch them on to keep them | - |

Sounds (`sounds.<id>.key|volume|pitch` in config.yml): Minecraft's own sounds, so no resource pack is needed; every default exists on Paper 1.20.6 and 26.x. Any key works, also one of your own pack; '' is silent, an invalid key falls back to the default. None of them sounds like real danger.

| Sound | Default key | Volume | Pitch | Other quiet choices |
|---|---|---|---|---|
| `yawn` (yawning, Heavy eyelids from Overtired, the warning of nodding off) | `minecraft:entity.fox.sleep` | 0.6 | 0.7 | `minecraft:entity.horse.breathe`, `minecraft:entity.sniffer.sniffing` |
| `whispers` (a list, one at random, never twice in a row; category voice, 6-10 blocks to one side) | `particle.soul_escape`, `ambient.soul_sand_valley.additions`, `ambient.cave`, `ambient.warped_forest.additions` | 0.25-0.4 | 0.55-0.85 | - |
| `second_wind` | `minecraft:block.beacon.power_select` | 0.5 | 1.4 | `minecraft:block.amethyst_block.resonate`; `minecraft:entity.warden.heartbeat` (reads like a Warden nearby) |
| `watcher_appear` | '' (silent) | 0.3 | 0.6 | - |
| `watcher_vanish` (played 6 blocks towards where it stood) | `minecraft:particle.soul_escape` | 0.35 | 0.5 | - |
| `afterimage_vanish` | `minecraft:block.amethyst_block.chime` | 0.2 | 0.6 | - |
| `nodding_off_averted` | '' (silent) | 0.4 | 1.0 | - |

An own `hallucinations.custom_yawn_sound` of 0.32.0 is still used for the yawn; the old pack key `vystorm:insomnia.yawn` counts as unset.

- `microsleep.unannounced: true` brings back the microsleep of 0.32.0 without a warning (it also ignores the calm rules, as in 0.32.0).
- **Second wind** (`rewards.second_wind.enabled`): the first time a player reaches Overtired in an awake cycle, a heartbeat and 3 minutes of Speed I and Haste I, then fatigue +5. Once per awake cycle (stored with the player; a new cycle starts after resting below Tired).
- **Calm visuals** in `/vsettings` → Sleep: a player can switch off every effect that changes what they see (heavy eyelids, afterimages, the Watcher, shadow, darkness, blindness, sight loss, the blink of nodding off). Sounds and texts stay.
- Everything a player saw is listed in the Hallucinations tab of the fatigue menu and in `/insomnia triggers`.
- `/insomnia admin effect <player> <effect>` shows any effect at once, whatever the switches and the calm rules say: the ids above and `second_wind`. The Watcher preview also accepts a lit spot.
- Platforms: everything uses plain Bukkit calls or Vystorm Core's per-player block view and works on Spigot 26.x, Paper/Purpur 26.x and Paper 1.20.6.

## Feature switches (0.31.0)

Every feature has its own on/off switch in `config.yml`, listed with a one-line description in all seven languages in `/vadmin features`. Changes apply at once, except `web_page.enabled`, `tutorial.enabled` and the dream world layout (`dream.world.*`), which apply at the next restart. Core adds new switches to an existing `config.yml` with their comments; a missing switch counts as on.

- Master switch of the sleep: `sleep.enabled`. Off: beds behave as in vanilla (no sleep stages, no recovery from sleep, no dialog, no time acceleration, no naps, no new rested bonus). The Dream Realm keeps working through `/dream`. Stored fatigue is kept.
- New in 0.31.0: `sleep.quality.enabled`, `sleep.quality.cozy.enabled`, `activity.enabled`, `hallucinations.effects.<effect>` (one per effect), `dream.world.sky_islands.enabled`, `dream.world.natural_accents.enabled`, `dream.world.natural_objects.enabled`, `dream.world.decorations.enabled`, `menu.enabled`, `admin_tools.enabled` (`/insomnia admin reload` always works), `client_hud.enabled`, `web_page.enabled`, `tutorial.enabled`.
- New in 0.32.0: `rankings.enabled` (the rankings `sleep:nights` and `sleep:dreams` and the counting for them, see below).
- New in 0.33.0: `hallucinations.effects.heavy_eyelids`, `.whispers`, `.afterimage`, `.watcher`, `.nodding_off`, `microsleep.unannounced` (off), `rewards.second_wind.enabled`. Off by default since 0.33.0: `hallucinations.effects.footsteps`, `.creeper`, `.darkness`, `.blindness`, `.sight_loss`.
- Older keys keep their names and now also show in `/vadmin features`: `fatigue.exclude_creative`, `fatigue.exclude_spectator`, `sleep.cancel_vanilla_night_skip`, `sleep.wake_summary`, `sleep.dialog.day_naps`, `sleep.dialog.custom_time`, `sleep.acceleration.action_bar`, `player_menu.show_stage_to_players`, `integrations.cityclaim`, `integrations.bloodmoon`, `dream.world.dungeons_enabled`, `dream.world.ambient_light`.
- Values that switched something off before (`activity.* : 1.0`, `cozy_per_furnishing: 0`, a hallucination weight of 0, a density of 0) keep that meaning.

A command of a switched-off feature answers "This feature is switched off on this server."; its entry in tab completion and help disappears at once and comes back when the switch is on again.

## Placeholders (0.31.0)

With Vystorm Core 0.65.0 the plugin registers the namespace `sleep`: `fatigue`, `fatigue_int`, `debt`, `stage`, `stage_name`, `sleeping`, `rested_minutes`, `rested`, `caffeine_seconds`, `caffeine_doses`. Each works as `%vystorm_sleep_<key>%` (also through PlaceholderAPI) and as `{sleep:<key>}` in Vystorm texts; `/vadmin placeholders sleep` lists them. Examples: `%vystorm_sleep_fatigue_int%` shows `42`, `{sleep:stage_name}` shows `Tired`. A value of a switched-off feature is empty. All values answer on the server thread only.

## Rankings (0.32.0)

With Vystorm Core 0.67.0 or newer the plugin offers two rankings in its namespace `sleep` that Vystorm Boards 1.21.0 or newer can show on a board and that every text with Vystorm placeholders can use. Both list offline players too and show no fatigue values or places.

| Source id | Counts | Needs |
| --- | --- | --- |
| `sleep:nights` | Completed bed rests, including daytime naps | `sleep.enabled` |
| `sleep:dreams` | Visits to the Dream Realm | `dream.enabled` |

Counting starts with 0.32.0. The counts and the players' last known names are kept in `plugins/VystormInsomnia/data/sleep-counts.json` (a Core store like `data/fatigue.yml`), written together with the regular save of changed player data (`dirty_flush_seconds`) and when the server stops; older versions of the plugin ignore the file. With `storage.type: mysql` the counts stay in this file on each server.

Placeholders (`<key>` is `nights` or `dreams`, `<n>` is 1 to 100): `%vystorm_sleep_top_<key>_<n>_name%`, `%vystorm_sleep_top_<key>_<n>_value%`, `%vystorm_sleep_top_<key>_<n>_raw%`, `%vystorm_sleep_top_<key>_<n>_uuid%`, and for the viewer `%vystorm_sleep_rank_<key>%` and `%vystorm_sleep_value_<key>%`. Short form in Vystorm texts: `{sleep:top_nights:1:name}`, `{sleep:rank_dreams}`. A board in Vystorm Boards:

```yaml
elements:
  - {type: text, text: "<gold>Best sleepers", x: 16, y: 12, size: 22}
  - {type: top, source: "sleep:nights", x: 16, y: 48, rows: 10}
```

`rankings.enabled: false` removes both rankings at the next `/insomnia admin reload` and stops counting; the counts already kept stay. `/vadmin placeholders rankings sleep` lists them. On a Core older than 0.67.0 the plugin runs as before and offers no rankings; it needs Vystorm Core 0.84.0 or newer.

## Area flags

With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins** in Protect's area menu. Denying a flag switches off the following feature locally. Existing server settings still apply.

| Flag | Effect of denial |
|---|---|
| `fatigue` | Awake players stop gaining passive fatigue and sleep debt. |
| `hallucinations` | Players experience no new hallucinations, including afterimages. |
| `insomnia-mobs` | Personal insomnia mobs and Watchers cannot spawn at that spot. |
| `microsleep` | Players do not nod off or start a microsleep. |
| `day-naps` | Beds follow the normal daytime sleep rules. |
| `dream-world` | Players cannot enter the Dream Realm from a bed in the area. |
| `rest-bonus` | Campfire recovery, bedroom comfort and Rested bonuses are disabled. |

## Installation

Install Vystorm Core **0.84.0 or newer** and this JAR in `plugins/`. A fresh install starts with everything on (fatigue, sleep, hallucinations, microsleep, insomnia mobs, Dream Realm); chat reminders about sleep debt are off. Switch off what you do not want in `/vadmin features VystormInsomnia` or the optional setup (`/vadmin setup VystormInsomnia`). Existing servers keep their settings. Tested on Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2. Use **Java 25** on 26.x servers and Java 21 on Paper 1.20.6.

The first start creates `config.yml`, `stimulants.yml`, `mobs.yml` and language files. English, German, Simplified Chinese, French, Brazilian Portuguese, Italian and Russian follow Core's player language settings. Native dialogs and other modern Paper functionality remain in use where available; guarded Bukkit/chat implementations serve the other supported runtimes. Materials and entity types absent from an older server are diagnosed.

VystormCityClaim and BloodMoon are optional. City/rental sleep bonuses use CityClaim's regions published through Core. BloodMoon modifiers use its public registered service. Neither integration is a hard dependency.

## Commands and permissions

| Command | Purpose |
|---|---|
| `/insomnia [menu]`, `/vinsomnia [menu]` | Open the personal fatigue menu |
| `/insomnia status` | Stages, estimated progression, stimulant forecast and sleep quality |
| `/insomnia history [page]`, `/insomnia triggers [page]` | Read recent session history and hallucination explanations (also the History and Hallucinations tabs of the fatigue menu) |
| `/insomnia admin overview [page] [name]` | Inspect online players and targeted administrator actions |
| `/insomnia admin get <player>` | Inspect a player's values |
| `/insomnia admin setfatigue|setdebt <player> <value>` | Set 0–100 or use signed changes such as `+10` |
| `/insomnia admin sleep <player>` | Fully rest a player |
| `/insomnia admin effect <player> <effect>` | Show a named hallucination (or `second_wind`) at once, for a look |
| `/insomnia admin spawnmob <player> <tier>` | Spawn a personal encounter |
| `/insomnia admin reload` | Validate and reload runtime configuration and languages |
| `/dream`, `/wake`, `/dreamloot` | Enter near a safe bed, return safely, claim one pouch entry |
| `/dream quest <action>` | Saved story status, start, pause or current choice |
| `/vsettings` → Sleep | Personal sleep prompts, wake time and debt reminders |

`insomnia.use`, `insomnia.dream` and `insomnia.dream.quest` default to true. `insomnia.admin` and `insomnia.*` default to operators. World, fatigue, combat and safe-bed checks still apply to dream entry. Campaign permission does not bypass these checks.

## Configuration and storage

Use `/vadmin config VystormInsomnia` or edit the three YAML configuration files. Invalid reloads retain the previous valid configuration. Major sections are `fatigue`, `activity`, `sleep`, `dream`, `hallucinations`, `microsleep`, `insomnia_mobs`, `rested`, `rest.campfire`, `debt_reminder` and `player_menu`. Dream generation/seed changes require a restart. Storage changes require a restart. Reloading applies CityClaim and BloodMoon switches. Restart after installing a new dependency so its service can be discovered.

Before switching a network to MySQL, configure a distinct server ID on each server and run `/insomnia admin preflight` against Core’s shared database. It lists local player IDs missing from the shared table and overlapping IDs. At startup each named server imports its missing records once. Existing shared values win.

File-backed fatigue uses Core VersionedStore in `data/fatigue.yml`. Optional MySQL/MariaDB fatigue persistence uses Core's shared database settings, versioned migrations, server claims and one-time file import. Dream visits, quest progress and reward pouches use their own local Core-backed stores; the campaign is **per server**, not a network-wide SQL quest system. Do not copy an active server's player snapshots or reward ledgers between servers.

The pre-0.5 `data/players.yml` and `messages.yml` formats are not imported. Custom messages belong under the matching keys in `lang/<language>.yml`. Core restores missing default stimulant/mob entries; set an unwanted entry’s `enabled` switch to false.

## API and validation

Developers can obtain `InsomniaApi` from Bukkit's services manager and observe the public fatigue/sleep events. Server access remains on the main thread; the existing master task drives internally rate-limited systems. Optional services stay behind their adapters.

See the [changelog](CHANGELOG.md). The earlier German overview is retained in [README.de.md](README.de.md).

## License

Copyright (c) 2026 Esoren

Versions after 0.29.1 are licensed under the GNU General Public License v3.0 (GPL-3.0), see [LICENSE](LICENSE).
Version 0.29.1 and earlier were released under the MIT License ([LICENSE-MIT-until-0.29.1.txt](LICENSE-MIT-until-0.29.1.txt)) and stay available under those terms.


## Support

Questions, bug reports and update news: [Vystorm Discord](https://discord.gg/U9DK6Huv7z)
