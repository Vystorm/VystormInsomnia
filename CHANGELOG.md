## 0.42.0-26.2 — 2026-12-27

- New languages: Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek. All texts are translated, 16 languages in total. Players get the language of their Minecraft client automatically or pick one with `/language`. Vystorm Core 0.92.0 has the same languages for its own menus and the language selection.
- Permission descriptions are in English.

## 0.41.0-26.2 — 2026-12-26

- Needs Vystorm Core 0.91.0 or newer.
- YAML error handling now comes from Vystorm Core: a broken config.yml, stimulants.yml or mobs.yml is still refused with its line and column and left unchanged, the settings menu still never saves over a broken config.yml, and a broken weekly nightmare file is still copied aside before it is written again.

## 0.40.1-26.2 — 2026-12-26

- `/dream`, `/wake` and `/dreamloot` from the console now answer with the "only available to players" text from the language files (in the server's language) instead of a fixed English line.

## 0.40.0-26.2 — 2026-12-22

- New `enabled_worlds` list (whitelist): when it is not empty, Insomnia runs only in the worlds listed there. `disabled_worlds` stays as the blacklist; a world on both lists counts as disabled. The Dream Realm always works, even when it is not on the whitelist.
- Both world lists accept `*` (any text) and `?` (one character), so `[dungeon_*, tmp_*]` also covers worlds that other plugins create on the fly.
- Spanish: all texts, the tutorial and the setup questions are now available in Spanish. Players with a Spanish game language (Spain or Latin America) get them automatically.
- mobs.yml: a tier's `entities` can now list MythicMobs mobs (`mythic:<id>`) and Vystorm Mobs mobs (`vystorm:<id>`) next to vanilla types. They keep their own health, damage and drops, are visible only to the tired player like the vanilla ones, and get the level `mob_level` (default: the tier number). If such a mob cannot be spawned, the console says so once and the tier uses its vanilla types.

## 0.39.1-26.2 — 2026-12-22

- config.yml: every setting now has a short explanation in plain English, which the config editor (/vadmin config) shows as well. The file lists the common settings first and groups the technical ones under ADVANCED headings. No setting, default or behaviour changed, and an existing config.yml is kept as it is.

## 0.39.0-26.2 — 2026-12-20

- `/insomnia` menu: shorter tab names that fit (Status, History, Visions, Dreams, Hub). The Hub tab now opens the Vystorm main menu at once instead of showing a page with a single button.
- The Status tab says "Rested" instead of "Rested bonus", so the line is no longer cut.
- Dream Realm tab: its buttons have icons and a little space between them.
- Russian: "State" was translated as "country"; it now reads "Состояние" in the menu, the dialog and the web page.

## 0.38.0-26.2 — 2026-12-17

- New default `storage.type: auto`: it follows Vystorm Core (shared database on = mysql, off = files). Existing configs that name `yaml` keep it.
- With Core 0.88.0 or newer, fatigue, sleep debt and dream-quest progress move to the next server through Core's player hand-off, with Core's one lock per player. The players table stays as a copy. Sleep counts for rankings and pending dream rewards stay on the server where they happened.
- Inside: the code is split into smaller parts by feature, the way Vystorm Core is. Apart from the points above, commands, permissions, configs and saved data stay the same.
- Requires Vystorm Core 0.88.0 or newer.

## 0.37.0-26.2 — 2026-12-16

- AFK players no longer hold up the night: an awake player without any input for the AFK time (`fatigue.pause-afk.threshold_seconds`, 5 minutes by default) is not counted when time runs faster for sleepers. Works without an AFK plugin; switch: `sleep.acceleration.ignore_afk`. NPCs (Citizens and others) and vanished players are never counted.
- New `disabled_worlds` list: in these worlds Insomnia does nothing at all (no fatigue, no hallucinations, no insomnia mobs, no sleep stages, dialog or naps); beds work as in vanilla there.
- Fewer chat lines while sleeping: "Full recovery in 60s", deep sleep, fully rested and "You wake up" now show in the action bar. `sleep.messages: chat` brings the chat lines back, `off` hides them. The wake summary stays in chat.
- Runs on Folia: fatigue, sleep, hallucinations, microsleep, the Watcher, insomnia mobs and the HUD work there, each player on his own thread. The dream realm stays off on Folia, which cannot make worlds at runtime (one line in the console); day naps still work.
- Requires Vystorm Core 0.88.0 or newer.
- The sleep and nap question now closes when the player leaves the bed for any reason (the bed was removed, damage or a plugin woke him, he got up, morning came). Before, it could stay on screen after the sleep had ended.

## 0.36.3-26.2 — 2026-12-12

- Minecraft 1.20.6 only: the dream realm can be entered again. `/dream` and the dream choice when going to bed stopped with an error.

## 0.36.2-26.2 — 2026-12-12

- Italian: the plugin no longer mixes in English words. Fatigue, the nap dialog, the dream realm and the Dream Pouch now read in Italian everywhere (status line, menus, admin overview).
- The [Settings] button in the sleep chat is now translated in French, Italian, Portuguese and Russian, and the nap dialog title in French and Portuguese; the Russian dream exit item is no longer named in English, and the French one reads correctly.

## 0.36.1-26.2 — 2026-12-10

- Everything is on by default again (with Vystorm Core 0.85.0 or newer): a new install starts with all features on, exactly as shipped, and there is no "click to set it up" line any more. Switch off what you do not want in `/vadmin features VystormInsomnia` or in the setup wizard (`/vadmin setup VystormInsomnia`), which is now optional. Noisy chat messages are off by default. A server that installed this plugin with Core 0.84.0 and never changed it gets its features switched on once when Core 0.85.0 starts; anything you chose yourself stays as it is.
- Sleep debt chat reminders (`debt_reminder.enabled`) are off on new installs and when the key is missing; servers that already have the key keep their setting. Switch them on in `/vadmin config VystormInsomnia` ("Sleep debt reminders").

## 0.36.0-26.2 — 2026-12-09

- New installs start with all gameplay features off. They switch on when you run the setup wizard: Vystorm Core shows admins a "Click to set it up" line when they join, or type `/vadmin setup VystormInsomnia` (from the console `/vadmin setup VystormInsomnia all`). Existing servers keep their current settings.
- The setup question about fatigue speed no longer switches fatigue on by itself.
- Needs Vystorm Core 0.84.0 or newer.

## 0.35.1-26.2 — 2026-12-07

- Requires Vystorm Core again (the no-Core Lite mode was removed).
- Microsleep no longer writes a chat line: the dozing off shows itself (camera, darkness) and its short text appears in the action bar.

## 0.35.0-26.2 — 2026-12-06

- Small XP pickups accumulate the Rested bonus. A full bed rest clears pending Second Wind fatigue. Staff can preview the heartbeat without applying the boost or its cost.
- Sleep warnings only announce worsening fatigue. Dream admission uses the fatigue at bed entry. Companions no longer trigger their own Keep waves when helping a host.
- Dream loot and eligible chapters survive storage retries and restarts. A pouch claim delivers as many consecutive entries as fit. The Keep reports party progress and lets players retry a blocked wave.
- Sleep setup explains the pace, inactivity pause and shared clock policy. Players can wake on full recovery, mute fatigue sounds or dream invitations, and read the tutorial in Simplified Chinese.
- New installations can craft coffee with honey and cocoa. Players keep doses that tolerance would make ineffective. Owners can disable individual stimulants and mob tiers.
- Fatigue history survives reconnects. Admin adjustments record the operator and meter changes. Named servers can preview shared database imports, import missing players and journal failed departing saves.
- The unused sleep.independent_from_night_skip setting has been removed from new configs. Existing copies can be removed. Sleep recovery continues independently of night skips.

- The Fatigue menu shows the next stage, stimulant crash and pause reason. Its Dream Realm tab opens quests, rewards, the weekly challenge and companion invitations. Permanent quest choices now ask for confirmation.
- Admins can search and page through all online players. Full rest and debt resets ask for confirmation, and disabling admin tools also disables menu actions.
- Sleep chat supports custom hours and remembered choices. Use `/vinsomnia` as a shortcut for `/insomnia`; history, quest and invitation suggestions reflect what is currently available.

- Insomnia now runs without Vystorm Core. Players get tired while awake, see a message when their fatigue stage changes, and recover by sleeping in a bed. Lite mode saves fatigue separately across restarts. Install Vystorm Core 0.65.0 or newer for dreams, encounters, menus and server settings.

## 0.34.0-26.2

- With Vystorm Core 0.74.0 or newer and Vystorm Protect, the Plugins menu lets admins turn off fatigue gain, hallucinations, personal mob and Watcher spawns, microsleeps, day naps, dream entry and rest bonuses per area. Without this integration, gameplay stays the same.

## 0.33.0-26.2 — 2026-11-27

- The fatigue menu (`/insomnia`, or Fatigue in `/vmenu`) has three tabs now: **Status** as before, **History** with your recent fatigue and sleep-debt values and when you slept, rested or drank something, and **Hallucinations** with the hallucinations you had and the stage, fatigue and sleep debt that caused them. Until now these lists were only `/insomnia history` and `/insomnia triggers`. All 24 entries of the session are shown at once, newest first, with the time as minutes ago.
- Players without a Vystorm Screen get the same lists through two new buttons in the fatigue dialog, History and Hallucinations, with a button back to the status.
- Both commands stay and print the same pages as before. The history is still kept in memory only and is cleared on logout or restart. Texts in all seven languages.
- Players get tired 2.5 times slower. With the defaults a player now reaches Tired after about 6 h 40 min of normal play (was 2 h 40 min), Exhausted, where hallucinations start, after about 13 h 20 min (was 5 h 20 min), and Sleep deprivation after about 26 h 40 min (was 10 h 40 min). Sprinting, mining, swimming and combat still make it come sooner. Sleep debt follows the same pace. Sleeping, naps and campfires recover as fast as before, and a full sleep still clears everything.
- New setting `fatigue.slowdown` sets the whole pace in one value: 1.0 is the pace up to 0.32.0, 2.5 the new default, 3.0 three times as long (0.5 to 10). It is in the plugin's settings and in `/vadmin config` with a label in all seven languages. `fatigue.base_per_minute` and `fatigue.debt_per_minute` stay and are divided by it. The estimate "next stage in about ..." in `/insomnia status` and `/insomnia admin get` uses the new pace.
- Your config.yml is updated once: if `fatigue.base_per_minute` and `fatigue.debt_per_minute` still hold the old defaults (0.125 and 0.0875), it gets `fatigue.slowdown: 2.5`; if you changed either of them, it gets `fatigue.slowdown: 1.0` so your pace stays exactly as it was. The previous file is kept as `config.yml.before-0.33.0`, the console says which of the two happened, and `config_version` 3 keeps it from running again, so you can set any value afterwards.
- The setup question "How fast should players get tired?" now sets the slowdown: Slowly 5.0, Normally 2.5, Quickly 1.0 (the old default pace).
- Calmer, stranger hallucinations. The world now gets strange before it gets hard, and nothing interrupts you while you build: no hallucination comes while you place or break blocks, have a chest, furnace or other container open, or typed in chat, on a sign or in a book in the last 5 seconds, none during combat and none in the first 2 minutes after joining or waking up. Each player gets at most one per window (Tired 10 min, Exhausted 4 min, Overtired 2 min, Sleep deprivation 1 min), the same one never comes twice in a row, and the first one of every stage is a gentle one.
- New hallucinations, each only seen or heard by the tired player: **Heavy eyelids** (from Tired: standing still for 15 s, the view dims in one or two soft pulses; moving clears it at once, coffee stops it), **Whispers** (from Exhausted: quiet whispers 6 to 10 blocks to one side; turn towards them and they stop; another player within 8 blocks halves them), **Afterimages** (from Exhausted: one to three ghost blocks such as a flower or a torch at the edge of your view, gone when you look at them, walk close, or after 6 s; they only appear in empty air on solid ground and have no collision, so they never change where you can walk), **the Watcher** (from Exhausted, rare: a dark figure 24 to 40 blocks away in a dark spot; it vanishes when you look at it for two seconds or walk towards it; once per awake cycle while Exhausted, at most once an hour later) and **Nodding off** (see below).
- Nodding off replaces the microsleep without warning: first "Your eyes are heavy... move or you will nod off" in the action bar and a yawn; moving within 5 s shakes it off. At Overtired staying still only ends in a one-second darkness blink, at Sleep deprivation in the short microsleep as before (now 1 to 2 s). It never starts while you are busy or in combat.
- **Second wind**: the first time you reach Overtired (60) in an awake cycle you hear a heartbeat and get 3 minutes of Speed and Haste; afterwards your fatigue rises by 5. Once per awake cycle; a new one starts after sleeping below Tired, so leaving and joining again does not give another one. Switch `rewards.second_wind.enabled`.
- The stage messages now say what helps right now: a bed, a nap, a campfire or coffee.
- The hard effects of 0.32.0 are off by default now: blindness, darkness, other players vanishing, the creeper hiss and the zombie footsteps (`hallucinations.effects.*`), and the microsleep without warning (new switch `microsleep.unannounced`). They stay in this version: switch them on again to get them back. Yawning, the door and the shadow stay on.
- Every effect has its own switch under `hallucinations.effects` and its weight under `hallucinations.weights`, listed in `/vadmin features` with texts in all seven languages. New settings: `hallucinations.chance_tired` (0.03) and the `sounds` section (below).
- Players can choose **Calm visuals** in `/vsettings` → Sleep: no hallucinations that change what they see (dimming, ghost blocks, the Watcher, the darkness blink); sounds and texts stay.
- The Hallucinations tab of the fatigue menu and `/insomnia triggers` list every new effect by name in the player's language, also Second wind and a nod-off that was shaken off.
- Admins can look at each effect at once: `/insomnia admin effect <player> <effect>` now also knows `heavy_eyelids`, `whispers`, `afterimage`, `watcher` (also in a lit spot for the preview), `nodding_off` (the full warning and nod-off) and `second_wind`; it says when there is no free spot nearby.
- Your config.yml is updated once more (`config_version` 4, together with the pace update above and with the same backup `config.yml.before-0.33.0`): the five hard effects are switched off, unless you gave one of them its own weight, then it stays as it was; a switch you had turned off stays off. The microsleep gets its warning and lasts at most 2 s where it still had the old 4. The console says what happened and which effects it kept on.
- All hallucination sounds are Minecraft's own now, no resource pack needed: the yawn (also before nodding off) was a pack sound that stayed silent without a pack and is now a sleepy fox breath, whispers come from a small pool of quiet soul and cave sounds at a low pitch (never the same twice), Second wind has a soft rising chime, the Watcher leaves with a faint sigh and an afterimage with a faint shimmer. None of them sounds like real danger. Every sound is set under `sounds` in config.yml (key, volume, pitch; '' is silent; a key of your own pack works too); an own `hallucinations.custom_yawn_sound` of 0.32.0 is still used, the old pack key counts as unset.
- The Watcher is an invisible marker that only its player sees: it has no hitbox, cannot be hit or pushed, blocks no path, drops nothing, has no AI and is never saved with the chunk; a leftover after a crash is removed at start and when its chunk loads.
- Still requires Vystorm Core 0.65.0 or newer.

## 0.32.0-26.2 — 2026-11-22

- Rankings for boards: with Vystorm Core 0.67.0 or newer and Vystorm Boards 1.21.0 or newer, a board can show the players who slept the most nights (`sleep:nights`, a bed sleep until fully rested) and who dreamed the most (`sleep:dreams`, visits to the Dream Realm), for example `{type: top, source: "sleep:nights", rows: 10}` with a `text` element above it as the heading. The rankings use the plugin's placeholder namespace `sleep`. Both list offline players too and show no fatigue values or places.
- Counting starts with this update, so both rankings begin empty. The counts and the players' last known names are kept in the new Core store `data/sleep-counts.json`, written together with the regular save of changed player data and when the server stops. Going back to 0.31.2 is fine: older versions ignore the file. With `storage.type: mysql` the counts stay in this file on each server.
- The same rankings work as placeholders in every text that shows Vystorm placeholders: `%vystorm_sleep_top_nights_1_name%`, `%vystorm_sleep_top_nights_1_value%`, `%vystorm_sleep_rank_dreams%` and more, listed in the README. `/vadmin placeholders rankings sleep` shows them with their names in seven languages.
- New switch `rankings.enabled`, on by default and listed in `/vadmin features` in seven languages. Off, both rankings are removed at the next reload and nothing is counted; the counts already kept stay. With `sleep.enabled` off there is no nights ranking, with `dream.enabled` off no dreams ranking.
- The plugin still runs with Vystorm Core 0.65.0 or newer. On a Core older than 0.67.0 it offers no rankings and everything else works as before.

## 0.31.2-26.2 — 2026-11-20

- With `storage.type: yaml`, a player who leaves no longer makes the plugin rewrite the whole `data/fatigue.yml` at once. Their values are kept in memory and written together with everyone else who left in the same few seconds, so a wave of quits (for example after an event) costs one write instead of one per player.
- A player who rejoins before the write gets their values back as before. A clean stop or restart writes everything. After a crash, players who left in the last 5 or 6 seconds before it fall back to the last periodic save (`dirty_flush_seconds`), as players who were still online always did.
- The file format is unchanged, so you can go back to 0.31.1 at any time. MySQL storage is not affected.

## 0.31.1-26.2 — 2026-11-20

- Fixed: when `config.yml`, `stimulants.yml` or `mobs.yml` has a YAML mistake, the answer of `/insomnia reload` and the console now name the line and column of the mistake (before, only "while parsing a block mapping"). The file is never changed and the previous settings stay active; the settings menu no longer saves over a broken `config.yml`.
- Fixed: a `data/weekly-nightmare.yml` with a YAML mistake is copied to `weekly-nightmare.yml.broken-<date-time>` before the plugin writes it again.
- A dream command whose own switch is on but which depends on another switch now says which switch is missing: `/dream quest`, `/dream weekly`, `/dream invite` and `/dream join` answer "This needs “Dream Realm” (dream.enabled), which is switched off on this server." while `dream.enabled` is off. Seven languages, language key `feature_needs`.
- `/dream` with `fatigue.enabled` off: a player below the entry fatigue now hears that the dream needs the fatigue switch, instead of "You are not tired enough", which could never change while fatigue does not rise.
- README: the supported servers are written as tested: Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2. An outdated English block from 0.25.0 at the end of the German README is gone.

## 0.31.0-26.2 — 2026-11-18

- Requires Vystorm Core 0.65.0. Update Core before you update this plugin.
- Every feature can now be switched on and off. All switches are listed in `/vadmin features` with a label and a one-line description in all seven languages. Changes apply at once; `web_page.enabled`, `tutorial.enabled`, `integrations.*` and the dream world layout apply at the next restart. New switches are added to your existing `config.yml` with their comments, and a missing switch counts as on, so nothing changes until you switch something off.
- New master switch `sleep.enabled`: off means beds behave as in vanilla (no sleep stages, no recovery from sleep, no sleep dialog, no time acceleration, no naps, no new rested bonus). The Dream Realm keeps working through `/dream`.
- New switches for sleep and fatigue: `sleep.quality.enabled`, `sleep.quality.cozy.enabled`, `activity.enabled`, and one switch per hallucination effect under `hallucinations.effects` (yawn, footsteps, creeper, door, darkness, blindness, shadow, sight loss).
- New switches for the dream world layout: `dream.world.sky_islands.enabled`, `dream.world.natural_accents.enabled`, `dream.world.natural_objects.enabled`, `dream.world.decorations.enabled`.
- New switches for menus and tools: `menu.enabled` (fatigue menu, `/insomnia`, `status`, `history`, `triggers`), `admin_tools.enabled` (`/insomnia admin ...`; `reload` always works), `client_hud.enabled` (bars and toasts of the Vystorm client mod), `web_page.enabled`, `tutorial.enabled`.
- Older keys keep their names and now also show in `/vadmin features`: `fatigue.exclude_creative`, `fatigue.exclude_spectator`, `sleep.cancel_vanilla_night_skip`, `sleep.wake_summary`, `sleep.dialog.day_naps`, `sleep.dialog.custom_time`, `sleep.acceleration.action_bar`, `player_menu.show_stage_to_players`, `integrations.cityclaim`, `integrations.bloodmoon`, `dream.world.dungeons_enabled`, `dream.world.ambient_light`. The six older `enabled` switches without a label (`dream`, `dream.quests`, `dream.companions`, `dream.weekly`, `fatigue.pause-afk`, `sleep.daytime`) now have one.
- A command of a switched-off feature answers "This feature is switched off on this server." It is also gone from tab completion and help while the switch is off. The fatigue menu entry disappears while `menu.enabled` is off.
- Placeholders: the plugin registers the namespace `sleep` with 10 values (fatigue, sleep debt, stage, sleeping, rested bonus, caffeine). Examples: `%vystorm_sleep_fatigue_int%` and `{sleep:stage_name}`. They work in Vystorm texts and, through PlaceholderAPI, in other plugins. A value of a switched-off feature is empty.
- Tab completion and help follow a switch at once, without registering the command again.
- README: the German README now names all seven languages, the GPL-3.0 licence and what the build proves about server support.

## 0.30.0-26.2 — 2026-11-17

- Requires Vystorm Core 0.64.0 or newer. Update Core before you update this plugin.
- The order in which Vystorm plugins react to the same event is now set in one place, Vystorm Core (`event-order` in Core's `config.yml`). The protection in the dream (no damage between players, the mob damage and explosion rules) now denies before other plugins act.
- Console messages about the configuration (update to a new version, a file that cannot be read) are now in English instead of German.
- License: GPL-3.0 from this version. Earlier versions stay under the MIT License.

## 0.29.1-26.2 — 2026-11-16

- Lighter on the server: the microsleep check (it runs for every online player) now looks at fatigue, cooldown and the next check time first and only reads a player's stored data when a microsleep could really start. Rested players cost almost nothing. Behaviour is unchanged.

## 0.29.0-26.2 — 2026-11-12

- Weekly nightmare challenge: each week (Monday 00:00 UTC) the Nightmare Keep gets rotating modifiers (swift, armoured or ferocious wardens, a bigger horde, darkness). Clear times form a weekly board, `/dream weekly` shows the modifiers, the time left and the five fastest clears, and the first clear of the week adds an extra reward to the dream pouch. Settings under `dream.weekly`, also in the first-run setup.

## 0.28.0-26.2 — 2026-11-11

- Shared dreams: while in the dream, `/dream invite <player>` asks another dreamer to join you (click to accept, or `/dream join`). Companions see your nightmare wardens, can fight them and are fought by them, and their kills count for your waves. Up to 3 companions (`dream.companions.max`); `/dream leave` or waking up ends it.

## 0.27.0-26.2 — 2026-11-10

- First-run setup: when the plugin is installed for the first time, admins answer a few questions or take the recommended settings, with a preview before anything is saved (needs Vystorm Core 0.54.0 or newer).
- All settings, including extra configuration files, appear in Core's new `/vadmin config` menu.

## 0.26.1-26.2 — 2026-11-08

- Fixed Rested hunger reduction and excluded sleepers incorrectly speeding up the night.
- Preserved earned Dream Pouch rewards when dream entry is disabled by a reload.
- Prevented stale player data after rapid reconnects and refused damaged fatigue records instead of resetting them.
- Rejected non-finite configuration values, applied CityClaim/BloodMoon toggles on reload, and cleared hallucination check data on logout.
- Enforced the documented Core 0.51.0 minimum and clarified configuration errors in all seven languages.

## 0.26.0-26.2 — 2026-11-07

- Added the shattered dream campaign. `/dream quest start` starts or resumes a saved, non-repeatable story across the existing Dream Realm dungeons. Complete the Crystal Vault to recover a lost guardian's memory, then choose `mercy` or `courage`. That choice sends you to the Cloud Ruins or Nightmare Keep. After completing it, choose `restore` or `master` and finish the remaining dungeon. Your two decisions lead to one of four permanent endings: Guardian of Dawn, Star Wanderer, Dream Liberator or Sovereign of Twilight.
- Fixed a brief owner-only mob spawn leak found by two-client packet acceptance: personal mobs and Dream Realm wave mobs are private before world tracking begins.
- Added all seven languages, persistent progress, permission checks and focused regression tests. Existing Spigot/CraftBukkit and Paper paths remain supported.
- See `FEATURE_VALIDATION.md` for the tested build and native server flows.

## 0.25.0-26.2 - Spigot / CraftBukkit compatibility

- Bukkit chat and entity lookup, cross-version gamerule lookup and shared message/teleport adapters preserve sleep and dream workflows.
- Requires Core 0.51.0 or newer.
- Daytime naps preserve and restore the original sleep-vote setting when players wake, teleport, sneak or disconnect.
- Existing configuration, player data and language files remain compatible.

## 0.24.0-26.2 (2026-11-06)

- Add complete French (`fr`), Brazilian Portuguese (`pt_br`), Italian (`it`) and Russian (`ru`) language bundles. Minecraft client locales and the Core language selector choose them automatically.
- Include translated tutorials in all four languages.
- Validate packaged language keys, placeholders, formatting and tutorial coverage in server-loader tests.

# Changelog

## 0.22.0-26.2

- Fixed: night-skip handling on Paper 1.20.6 (the skip reason type differs from 26.x; it is now read by name).
- Runs on Paper 1.20.6 – 26.x. Java 21 bytecode with `api-version: '1.20.6'`; newer servers still require their own Java version.
- Requires Vystorm Core 0.48.0 for portable dialogs and attribute lookup. On 1.20.6 menus and sleep choices use clickable chat because native dialogs do not exist. Configured materials/entities unavailable on a server are skipped with the existing diagnostics; all bundled gameplay content remains available.
- Uses shared gamerule constants and detects the actual daylight-wake call path instead of restricting it to version strings. Native dialogs remain available on newer servers.
- Adds offline `compat1206` to `check`, Java 21 bytecode/class-loading tests with isolated Paper 1.20.6 libraries, and native/chat fallback tests. Multiplayer runtime acceptance remains pending.

## 0.21.0-26.2

- New: sleep debt reminders. Awake players with at least 50% sleep debt receive a localized reminder to recover in a bed, even when coffee or campfire rest keeps fatigue low. The reminder repeats at most every 15 minutes per session; sleep, dream visits, microsleep, death and paused fatigue defer it. Players can disable reminders under `/vsettings` → Sleep, stored through Core PlayerPrefs. Server owners can configure `debt_reminder.enabled`, `threshold` and `interval_minutes` in config.yml or Core's config editor; existing configs receive missing defaults without replacing custom values. Uses `insomnia.use` and the existing master runtime task.

## 0.20.0-26.2

- New: caffeine forecast in `/insomnia status` and `/insomnia admin get <player>`. While a stimulant effect or crash is pending, shows remaining minutes/seconds, doses since full rest and fatigue after the crash based on current values. Includes suppressed fatigue and the accumulated crash, capped at 100%; activity and sleep can still change the outcome. Uses the existing permissions and Core language files (en/de/zh_cn), without additional configuration or runtime tasks.

## 0.19.0-26.2 (unreleased)

- New: wake-up summary. Getting out of bed before you are fully rested now tells you what the nap did: "You slept 14 s: fatigue 78% → 52%, sleep debt 30% → 22%. Sleep until you are fully rested for the full effect." Nothing is shown when less than one percent changed, after a full rest (that keeps its own message) or for dream-realm sleep. New config key `sleep.wake_summary` (default `true`, in the config editor).

## 0.18.0-26.2 (unreleased)

Needs Vystorm Core 0.45.0 for the commands.

- Simplified Chinese (zh_cn) translation
- `/insomnia`, `/dream`, `/wake` and `/dreamloot` now run through Vystorm Core's command system: subcommands, help, tab completion and error messages in the player's language (`/insomnia verlauf`, `/insomnia admin müdigkeit Steve +10`, `/insomnia 记录` work next to the English names for everyone), a clickable `/insomnia help` (`hilfe`, `帮助`), a "did you mean" for typos and entries in `/vhelp`. New localized root commands from the language files (`commands.*`): German `/schlaflos`, `/traumreise`, `/aufwachen`, `/traumbeute`, Chinese `/失眠`, `/入梦`, `/醒来`, `/梦境奖励`; which languages are active is set server-wide in Core (`commands.localized-aliases`). The English commands and all their arguments stay as they were. The commands are no longer declared in plugin.yml; with an older Core they are missing and the log says so.

- New: sleep dialog. When you lie down at night, a dialog asks what you want: sleep until morning (06:00), noon (12:00), evening (18:00) or the next night (22:00), until an own hour (hour picker 06:00 … 05:00), enter the dream realm (only shown while you may enter it: dream enabled, `insomnia.dream`, Survival, enough fatigue; cooldown, combat and region checks stay with `/dream`), or get up. Closing the dialog (ESC, "Keep sleeping") keeps your saved choice. Wake-up times always mean the coming day (the day that starts at the next 06:00). A checkbox "Don't ask again" makes the choice automatic. Day naps get a short dialog (keep napping, dream realm, get up) only while the dream realm is open to you, because the clock never runs faster for a nap. Bedrock players (Floodgate) and players who choose so get the same choices as clickable chat.
- New: personal settings in `/vsettings` → Sleep: ask with a dialog / use my saved choice without asking / ask in chat, the saved choice, and the own wake-up hour (Core `PlayerPrefs`).
- New: time acceleration instead of the instant night skip. The more players of a world sleep, the faster the clock runs: `speed = min_speed + (max_speed - min_speed) × (sleeping / players) ^ curve` (defaults 2, 10, 1.0: 1 of 4 sleeping = 4×, 2 of 4 = 6×, everyone = 10×, a night then takes about a minute, roughly one full Insomnia sleep cycle). Spectators and players ignored for sleeping are not counted. Everyone in the world sees "2/4 sleeping – time runs 6× faster" in the action bar. The clock runs towards the earliest wake-up time of all sleepers; each sleeper wakes at their own time ("You wake up. It is 06:00") and the next earliest takes over. Vanilla's daylight wake is held back for sleepers whose time is later (same 26.2/26.3 check as day naps). Rain and thunder clear when the morning passes, as with the vanilla skip. Vanilla's skip is stopped by cancelling its night-skip event; no gamerule is changed (raising `players_sleeping_percentage` above 100 would show every sleeper "No amount of rest can pass this night"), so nothing needs restoring after a reload or crash. Worlds whose `players_sleeping_percentage` is above 100, worlds with `advance_time` off, the dream world and non-overworld worlds are left alone. One small timer per world runs only while someone there sleeps; it also follows other plugins or `/time` setting the clock back.
- New config keys (all with defaults, in the config editor): `sleep.dialog.enabled`, `sleep.dialog.day_naps`, `sleep.dialog.presets.morning|noon|evening|night` (clock time hh:mm, `''` hides one), `sleep.dialog.custom_time`, `sleep.acceleration.enabled`, `min_speed`, `max_speed`, `curve`, `worlds` (empty = all), `action_bar`. Existing config files use the defaults without being rewritten. New language keys `sleep_choice.*` and `setting.sleep.dialog.*` / `setting.sleep.acceleration.*` (en/de). No new permission, no storage change.
- With the sleep dialog on, the old chat hint "Rest here, or choose /dream" is no longer sent (the dialog shows the same choice).
- Fixed: on Minecraft 26.3 a daytime nap ended at once, because the check that keeps napping players in bed against the vanilla daylight wake only accepted 26.2. The wake call path is unchanged in 26.3 (checked against the Paper/Purpur 26.3 server jars), so 26.2 and 26.3 (and their patch releases) are now accepted; unknown versions still fail open and let the player wake.

## 0.17.0-26.2 (2026-10-30)

- New: resting by a campfire. Out in the wild without a bed, players stand still for a few seconds next to a lit campfire or soul campfire and their fatigue slowly drops (0.2 per second), but never below 30 %. Moving, combat, sleeping or Creative/Spectator end the rest; the action bar shows the progress, `/insomnia status` and `/insomnia history` show it too. Sleep debt and the rested bonus still need a real bed. Runs in the existing runtime tick, the block search only happens for players who already stand still. Config: `rest.campfire.enabled`, `radius`, `settle_seconds`, `fatigue_per_second`, `min_fatigue` (on by default, also in the server settings and the config editor).
- New: sleep overview for admins. `/insomnia admin overview` or the new "All players" button in the fatigue menu lists every online player, most tired first, with stage, fatigue, sleep debt and whether they are asleep or resting. Click a player for their values and quick actions: fully rest, clear sleep debt, fatigue −20 / +20. The console gets the list as text. With Vystorm Core 0.43.0+ the same player dialog also opens from Core's player menu (sneak + right-click a player); other players see there only how tired someone looks (stage, no numbers). Config: `player_menu.enabled`, `player_menu.show_stage_to_players` (both on). No new permission: the overview needs `insomnia.admin`.
- Loot now uses Vystorm Core weighted loot tables (Core 0.44.0+): the drops of each nightmare mob tier in `mobs.yml` become the own table `vystorminsomnia:mobs/tier_<id>` (mode each, same chances and amounts) and are rolled through `category:mob_drop_common`. New per-tier key `tiers.<id>.loot_table` (Core table or category id, empty = the category). Drops stay owner-only, the ECHO_SHARD window limit still applies; amounts above 64 are capped to one stack. Older Cores keep the built-in roll. Dream dungeon rewards are fixed lists and stay as they are.
- Nightmare mob drops follow the Vystorm Core mob loot rule (Core 0.44.0+, capability `mob-loot`): what drops is the tier's own list, how good only the tier's loot level (`tiers.<id>.loot_level` in `mobs.yml`, default 15 per tier id: 15/30/45; Core `loot.mob-level-luck`). The owner's luck (Luck attribute, item or pet bonuses) no longer changes them. Each drop's rarity now follows its chance, so at level 0 the odds are exactly the configured ones and higher levels make the rarer drops likelier. Nightmare mobs are claimed for Insomnia (`MobLoot.claim`), so SpawnDirector and VystormItems never roll them a second time; VystormItems monster drops are added to the Insomnia roll as owner-only drops.
- No data or storage changes; existing config files use the defaults of the new keys without being rewritten.

Fixed (before release):

- The "fatigue -20 / +20" buttons in the admin player dialog moved the shown fatigue by the stimulant suppression as well (a player under a stimulant could jump by 40 or not change at all). They now change the shown value by exactly 20.
- Campfire rest skipped about every other second when the server timer fired a few milliseconds early, so the start and the action bar lagged behind.
- `/insomnia admin setfatigue <player> <value|+n|-n>` had the same stimulant miscalculation as the dialog buttons: under a stimulant the shown fatigue landed off by the suppression (`+10` could even lower it). The value now sets or shifts the shown fatigue exactly, as the command reply says.

## 0.16.0-26.2 (2026-10-29)

- New: `/insomnia status` now shows the next fatigue stage and roughly how long until you reach it at normal play (for example "Next stage: Exhausted in about 1 h 20 min"). The estimate uses `fatigue.base_per_minute`; sprinting, mining and combat make it come sooner. It is hidden while fatigue is paused, while sleeping and in the last stage. `/insomnia admin get` shows it too.
- `/insomnia admin setfatigue|setdebt` accept relative values: `+10` adds 10, `-5` removes 5 from the current value (still clamped to 0-100). Plain numbers set the value as before; a signed negative such as `-5` used to set 0 and now subtracts 5.
- New language keys `status_next.minutes` and `status_next.hours` (en/de). No config or permission changes.

## 0.15.1-26.2 (2026-10-28)

- Registers itself for the Vystorm Core update check (Core 0.40.2+); older Cores are unaffected.

## 0.15.0-26.2 (2026-10-28)

- New: cozy bedrooms. Furnishings within 4 blocks of the bed make you sleep better: carpet or wool, a potted plant, a bookshelf, a lantern or candle, a painting or item frame and a chest or barrel. Each kind counts once and adds 4 % sleep quality (up to +24 %), on top of roof, darkness and city. When you lie down you see your coziness score, what you already have and what is still missing; `/insomnia status` shows the same while you stand next to a bed. Tune or switch off with `sleep.quality.cozy_per_furnishing` (0 disables) and `sleep.quality.cozy_radius`.
- The general `/insomnia admin` usage hint now comes from the language files (`admin_usage`) instead of a hard-coded English line.

## 0.14.1-26.2 — Klarere Admin-Befehle und MIT-Lizenz

- Incomplete admin commands now show the matching usage line (for example `/insomnia admin setfatigue <player> <0-100>`) instead of "player not found"; unknown admin subcommands show the subcommand list.
- `setfatigue`/`setdebt` reject `NaN` and `Infinity`; stored fatigue and sleep debt can no longer become NaN (an already corrupted value reads as 0).
- `/dream`, `/wake` and `/dreamloot` no longer suggest player names on tab, since they take no arguments.
- Released under the MIT License (`LICENSE`). No config, permission or data changes.

## 0.14.0-26.2 — Drei prozedurale Dungeons

- Added variable Cloud Ruins courtyards, Crystal Vault chambers and Nightmare Keep arenas, surveyed on supported lower terrain with walkable approaches from arrival. No schematics or fixed world positions.
- Restored personal waypoint exploration, ordered crystal interactions and warden waves using stable per-visit reward receipts. Wrong crystal order resets progress; uncredited mob deaths leave a replacement slot.
- Added localized entrance directions and encounter instructions; `/dream` repeats directions during a visit. Existing inventory isolation and Dream Pouch delivery remain in Core.
- `dream.world.dungeons_enabled` enables all three sites (default true); layout version 17 rebuilds the disposable world on restart. No mirrored world or towers.

## 0.13.0-26.2 — Senken und natürlicher Unterwuchs

- Added shallow winding depressions to the continuous height field, blending smoothly through climate boundaries.
- Added coherent biome-specific ground patches, ferns, low azaleas and flowers on both landscape layers, plus exposed rocky slope patches. Existing objects and trees remain intact.
- Ground dressing follows `dream.world.natural_accent_density`; 0 disables it. Layout version 16 rebuilds the managed dream world on restart. No new runtime tasks or player data changes.

## 0.12.0-26.2 — Prozedurale Naturobjekte

- Added an independent procedural object generator for variable fallen wood, weathered boulders, mushroom groups and mineral formations on both terrain layers.
- Object placement validates the whole shape before writing, preserves existing solid terrain/trees and keeps arrival clear. Seed controls position, orientation and dimensions; no schematics or fixed landmark positions.
- Added `dream.world.natural_object_density` (0–100, default 65). Layout version 15 includes this control; geometry changes require restart.

## 0.11.0-26.2 — Prozedurale Himmelsinseln und Biomdetails

- Added a second continuous 3D density field for floating upper island groups, with variable relief, tapered undersides and interior openings. No fixed island centers or templates.
- Seeded biome-specific flower/mushroom patches, mineral ridges, hanging roots and upper-island trees follow generated surfaces.
- Independent 0–100 configuration for sky island coverage and natural accents; layout version 13 includes both controls in the rebuild hash. Lower terrain, arrival and dream-time bossbar remain intact.

## 0.10.1-26.2 — Traumzeit als Bossbar

- Show remaining dream time as a localized m:ss bossbar, draining against the existing visit deadline. Yellow/red warnings near expiry; removed on every visit cleanup. Replaces repeated five-second chat updates without adding scheduler tasks.

## 0.10.0-26.2 — Hügel, Rücken und Täler

- Added broad multiscale hills, rolling valleys and rounded ridges. Climate weights blend meadow, forest, crystal, garden and night relief continuously across biome borders.
- Increased vertical headroom to y191; natural terrain stays below y164, leaving space for tree canopies without clipped peaks.
- Exposed rock on steep slopes, short tree roots on uneven ground and mineral clusters anchored to their local hillside. Decoration no longer overwrites natural slopes.
- Preserved the single natural landscape without mirrored terrain or gameplay structures. Layout version 12 rebuilds only the managed disposable dream world.

## 0.9.0-26.2 — Natürliche Biomlandschaft

- Replaced preformed island bodies with a full seeded 3D density field: natural land topology, overhangs and interior openings.
- Removed the mirrored ceiling, offset world, towers, dungeon buildings, ruins and artificial routes from the active layout. Landscape comes first; gameplay structures are deferred.
- Five coherent climate-based biome regions with matching Minecraft grass/foliage biomes, clustered vegetation and sparse low mineral outcrops. Spawn uses naturally supported terrain with a small clear arrival area.
- Core visit/return safety and existing reward-pouch contents remain intact. No new dungeon rewards in the landscape-only layout.
- Layout version 11 rebuilds only the managed disposable dream world.

## 0.8.0-26.2 — Seedbasierte Inselanordnung

- Replaced fixed island and landmark coordinates with a deterministic spatial generator shared by terrain, paths, architecture and interaction metadata.
- Staggered island elevations and curved rising routes connect nearby groups; satellites vary in size and placement. Spawn remains stable, tower counterparts retain matching safe arrival heights.
- Dungeon foundations have clipped corners instead of full square slabs; bridges use thin decks instead of deep repetitive stone fins. Dungeon room templates remain authored.
- Layout version 7 regenerates only the Core-managed disposable dream world on restart.

## 0.7.0-26.2 — Gespiegelte Inselwelt

- Replaced the small flat arena with bounded, seed-varied floating island groups, five biome palettes, branching trees, curved paths and distinct authored dungeon architecture.
- Added two normal-gravity representations of the same world, each with vertically mirrored inert scenery overhead.
- Added three paired button towers; shared dungeon IDs preserve progress and prevent duplicate reward claims across sides. Transfers retain the visit deadline and are rejected during encounters, combat, recovery or unsafe arrival.
- Six plugin-owned arrival chunk tickets prevent destination chunks unloading during transfer; all tickets are released on shutdown/failure.
- Added configurable decoration density, static ambient lighting and tower timing/effects. Geometry settings take effect on restart through the managed-world layout hash (layout version 5).
- This is a bounded first world-generation implementation. Random room graphs, side-dependent puzzle variants and flowing waterfalls remain future content.

## 0.6.0-26.2 — Traumweite

- Added daytime bed rest and explicit `/dream` entry, `/wake` return, and `/dreamloot` reward claims.
- Added a Core-managed finite dream world with Cloud Ruins waypoints, ordered Crystal Vault interactions, and bounded owner-targeted Nightmare Keep waves.
- Dream rewards are credited durably and idempotently to Core RewardPouch before a dungeon is marked complete; full inventories retain pending rewards.
- Dream duration, entry threshold/world allowlist, warnings, rewards, world identity, and encounter waves are configurable.
- Dream recovery uses elapsed online sleep time and does not grant the full-rest reset or rested bonus.
- Requires Vystorm Core 0.32.0 (`managed-worlds`, `reward-pouch`).
- Verified the new dream flow with two real clients on local Purpur 26.2, including dungeon completion, daytime sleep, owner isolation, reward delivery, timeout, and forced-crash recovery. The broader baseline/optional-integration release matrix remains incomplete; no live deployment.
