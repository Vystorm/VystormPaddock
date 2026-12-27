## 1.28.0 — 2026-12-27

- New languages: Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek. All texts are translated, 16 languages in total. Players get the language of their Minecraft client automatically or pick one with `/language`. Vystorm Core 0.92.0 has the same languages for its own menus and the language selection.

## 1.27.0 — 2026-12-26

- Needs Vystorm Core 0.91.0 or newer.
- YAML error handling now comes from Vystorm Core: a config.yml with a typo is still left as it is and reported with line and column, the same as before.

## 1.26.2 — 2026-12-26

- Stopping or reloading the plugin now closes every paddock menu a player has open (stable, riders' chest, choices, herd book, race tracker), so no icon can be taken out of a menu that no longer answers clicks.

## 1.26.1 — 2026-12-22

- config.yml: every setting now has a short explanation in plain English, which the config editor (/vadmin config) shows as well. No setting, default or behaviour changed, and an existing config.yml is kept as it is.

## 1.26.0 — 2026-12-20

- Stable menu (`/paddock`, then Stable): no more "3 entries" line under the title, the capacity bar already shows "Stable (3/10)". The search field is just called "Search" and shows "Name or animal type" inside it.
- The store button reads "Store animal" when you neither ride nor look at an animal, and tells you why when you point at it (screen and chest menu).
- Herd book: "Remove entry" is now the last button of an animal, after "Manage" and "Trusted riders".
- "Page 1/1" is only shown when a list really has more than one page. Buttons like "Call my last mount" or "Join a race" come first in the bottom row, before the page arrows. The page arrows themselves also only appear when there is a second page, and an empty list no longer repeats "No matching animals" next to itself.
- Stable chest menu: the sort button just says "Sort: oldest first" (clicking it still changes the order).
- Shorter field names in the animal details so they are no longer cut on screens (French, Italian, Portuguese, Russian and German).

## 1.25.0 — 2026-12-17

- Everyday actions are in the menus now, nobody has to type them. Look at an animal (or ride it), open `/paddock` and choose "Manage": claim it, rename it, trusted riders, sell or give it away, release it, and its owner, health, speed and jump. The stable menu also shows an offer you got (accept or decline) and calls your last mount. The herd book can stop the way-finder, the race menu joins and stops a race and switches bet invitations and record messages, and "Trusted riders" can remove a player from all your animals at once.
- Help and tab completion show players 1 command instead of 21: `/paddock`. All old commands keep working with the same permissions, also for command blocks and scripts. Admins still see `course` and `reload`. If the stable menu is switched off, the commands are listed as before.
- All of this works with and without the resource pack. While you ride, the menus open as chest menus at once, without the "Get off your mount first" line.
- The stable chest menu shows 36 animals per page (was 45) to make room for the new buttons.
- Fixed: `/paddock compare` often said "Look at another horse" although you were looking at one.
- Everything is on by default again (with Vystorm Core 0.85.0 or newer): a new install starts with all features on, exactly as shipped, and there is no "click to set it up" line any more. Switch off what you do not want in `/vadmin features VystormPaddock` or in the setup wizard (`/vadmin setup VystormPaddock`), which is now optional. Noisy chat messages are off by default. A server that installed this plugin with Core 0.84.0 and never changed it gets its features switched on once when Core 0.85.0 starts; anything you chose yourself stays as it is.
- Members of a Vystorm Estates plot or a Vystorm Protect area may ride and use the animals the owner of that area keeps there, without `/paddock trust`. It ends at the border and as soon as someone is removed from the area. Switch `region-members.enabled` (default on; needs Vystorm Core 0.88.2).
- Inside: the code is split into smaller parts by feature, the way Vystorm Core is. Apart from the points above, commands, permissions, configs and saved data stay the same.
- Requires Vystorm Core 0.88.0 or newer.

## 1.24.0 — 2026-12-16

- Runs on Folia: herd tracking, races, training and calling an animal work there too.
- Requires Vystorm Core 0.88.0 or newer.
- Blowing a goat horn calls the animal you last rode, like `/paddock call` (same cooldown, distance and world rules; switch `call.horn`). Nothing happens for players who never rode an own animal.
- `/paddock compare` now also plans a foal of the two horses: the range of speed, jump and health a foal can get (by the vanilla breeding rule) and the chance it beats the better parent. Foals born from this version on remember their parents, so compare also says when two horses are parent and foal or (half) siblings.

## 1.23.2 — 2026-12-12

- Minecraft 1.20.6 only: the typed name question for trusting a rider no longer stops with an error. It is only used when the player list is not available, so most servers never saw this.

## 1.23.1 — 2026-12-12

- French, Italian, Brazilian Portuguese and Russian: the stable, herd book, race course and horse comparison texts were rewritten. They replace machine translations that showed wrong words in menus (for example "Original title: Show Me the Way" in the Russian herd book, or "lessons" instead of "race courses").
- The /paddock help in these four languages now describes the race course, herd book and call commands correctly.

## 1.23.0 — 2026-12-09

- New installs start with all gameplay features off. They switch on when you run the setup wizard: Vystorm Core shows admins a "Click to set it up" line when they join, or type `/vadmin setup VystormPaddock` (from the console `/vadmin setup VystormPaddock all`). Existing servers keep their current settings. The setup offers three groups: animal claims and protection, stable and calling, and training. Races, betting, trade and the menus stay on.
- Requires Vystorm Core 0.84.0 or newer.

## 1.22.2 — 2026-12-07

- Requires Vystorm Core again (the no-Core Lite mode was removed).
- A new course record no longer posts a chat line to everyone online. Firework sparks and a firework sound mark it at the rider, and the rider still gets his own finish line. Set `races.announce-records-in-chat: true` to get the chat line back.

## 1.22.1 — 2026-12-06

- Mounts check for safe ground before a call or summon. Calls respect passengers, and failed retrievals leave the stable browser open. Herd tracking now shows elevation.
- New riding grants cover riding alone. Owners can revoke access across their herd. Animal sales transfer tame ownership and herd records, and refuse Pets-managed animals before payment.
- Riders choose their course at the start. Race guidance shows the next gate, times include milliseconds, and edited courses refund affected betting books. Staff can correct individual times and archive standings before changing the checkpoint radius.
- Outstanding stakes and credits survive restarts. Vault failures retain a reference for retry or staff review, and offline bettors receive settlement receipts.
- Invalid settings keep features closed at startup. Broken course data stays available for repair, and the herd book archives displaced locations.
- Training reports recovery, progress and interruptions. Stable sort choices and the last ridden animal persist. The setup wizard accepts the runtime stable capacity range.

## 1.22.0 (2026-12-03)

- Stable is now in the Character section of the Core hub. Both Stable views let players store the animal they are riding or looking at, open training while mounted, and return to the hub.
- Trade buttons and clickable stable listings now remember the displayed offer or animal. Releasing an animal, removing a herd entry, and course edits that erase records ask for confirmation. Invalid edits leave races running.
- The Herd Book, trusted rider list, and race course chest menus now have page controls. Races lets players choose an eligible rider, outcome and stake before confirming a bet. The race command and its help and completion use the race permission.
- Paddock now starts even if Vystorm Core is missing or older than 0.65.0. In Lite mode, taming a mount claims it, and existing claims and trusted riders still work. Install Core 0.65.0 or newer to access stored animals, commands, menus and races.

## 1.21.0 (2026-11-29)

- With Vystorm Core 0.74.0 or newer and Vystorm Protect, open **Plugins** in the Protect area menu to control animal and environmental protection, automatic claims on taming and breeding, stable storage and summoning, animal calls, races, training and bet placement. Without these area controls Paddock follows its existing settings as before.

## 1.20.0 — 2026-11-27

- Trusted riders in the menu: the herd book (`/paddock herd` or `/vmenu`) has a "Trusted riders" button in each animal's view (in the chest menu: shift + left click on the animal). It lists the players who may ride that animal, each with a remove button and a confirmation, and "Trust a player". Nobody has to look at the animal and type `/paddock trust NAME` any more; the buttons run the same code with the same messages, and the commands stay.
- "Trust a player" opens Vystorm Core's player picker (online, nearby, recent and search) with Core 0.71.0 or newer, and comes back to the same animal's riders. With an older Core it asks for the name in a text window. The menu works as a Vystorm Screen and as a chest menu (Spigot, Paper 1.20.6, screens off); in the chest a rider is removed with a second right click.
- Trust is kept on the animal itself, so the animal must be loaded (a player nearby) to change its riders; animals in the stable keep theirs unchanged. With `trust.enabled` off the button is not shown and shift + left click shows the way as before.
- Still runs with Vystorm Core 0.65.0 or newer; your files are unchanged.

## 1.19.0 — 2026-11-22

- Two new rankings from the horse races: `paddock:race-records`, the riders who hold the record on the most courses, and `paddock:courses-finished`, the riders who have a time on the most courses. Vystorm Boards shows them on a board with `{type: top, source: "paddock:race-records", rows: 10}`, and the same values are placeholders, for example `%vystorm_paddock_top_race-records_1_name%` and `%vystorm_paddock_rank_courses-finished%`. They are counted from the best times that `races.yml` already holds, so riders who are offline are listed from the first start. Only courses with a start and a finish count; when two riders have the same time, the one who rode it first holds the record, as in `/paddock race`.
- The rankings need Vystorm Core 0.67.0 or newer, and Vystorm Boards 1.21.0 or newer to show them on a board. The plugin itself still runs with Vystorm Core 0.65.0 or newer; with an older Core it offers no rankings and everything else works as before.
- New switch `rankings.enabled`, on by default and listed in `/vadmin features` as "Rankings" in seven languages. Off, or with `races.enabled` or `claims.enabled` off, the rankings are not offered; the change applies at once without a restart.
- The file format of `races.yml` is unchanged.

## 1.18.2 — 2026-11-20

- New value `herd-book.max-animals` (default 200, as before; 1 to 10000): the most animals one player's herd book keeps. Breeders with more claimed animals no longer lose the oldest entries once the server raises it. It is added to your existing `config.yml` with its comment and applies on reload.
- A lower value shrinks a herd book the next time a new animal joins it; the animals unseen for the longest time drop out first, as with the old fixed limit.

## 1.18.1 — 2026-11-20

- `/paddock reload` with a YAML syntax error in `config.yml` keeps the last working settings instead of falling back to the defaults, and answers with the line and column of the error (also shown in the console, as on start). The file is never changed.
- `/vadmin features` shows every switch of the plugin with a readable name in the admin's language, for example "Course building" and "Checkpoint particles", instead of a name built from the config key such as "Races › Show checkpoints". The names exist in all seven languages.
- Commands that need another switch say which one: `/paddock course` and `/paddock bet` with `races.enabled` off, and `/paddock stable` (also plain `/paddock`) with `stable.enabled` off, answer "This needs “Horse races” (races.enabled), which is switched off on this server." (or “Virtual stable” (stable.enabled)). Before, `/paddock course` and `/paddock stable` vanished from help and typing them gave "unknown subcommand", and `/paddock bet` listed no books without saying why.
- README: describes race betting and `/paddock decline`, and names the platforms the plugin was tested on (Paper and Purpur 26.2, Paper 1.20.6, Spigot 26.2).

## 1.18.0 — 2026-11-18

- Requires Vystorm Core 0.65.0 or newer. Update Core before you update this plugin.
- Every feature can now be switched on and off in `config.yml`. A server that updates keeps working as before: the new switches are on, `protect-from-environment` and `call-across-worlds` stay off as they shipped, and the new keys are added to your existing `config.yml` with their comments. Each switch is listed in Core's `/vadmin features` with a one-line description in seven languages and applies at once, without a restart (only `tutorial.enabled` needs one).
  - The whole plugin: `claims.enabled`. Off: claimed animals are not protected (their claim stays on the animal), no menu, race, bet, trade or training runs, and every `/paddock` command except `reload` is switched off.
  - Animals: `trust.enabled`, `info.enabled` (info and compare), `death-notices.enabled`, `call.enabled`, `rename.enabled`, `breeding-records.enabled`, `pets-protection.enabled` (off: animals of Vystorm Pets are not protected by Paddock).
  - Stable: `stable.enabled` (store, summon, list), `stable-menu.enabled`, `stable-rest.enabled` (off: no healing in the stable).
  - Races: `races.course-editor.enabled` (off: courses cannot be built or changed; they stay saved).
  - Tutorial: `tutorial.enabled` (needs a restart).
  - Keys that already existed keep their names and are now listed as switches too: `auto-claim-on-tame`, `protect-from-environment`, `mount-on-summon`, `call-across-worlds`, `claim-foals`, `races.announce-records`, `races.show-checkpoints`, `betting.log`.
- A switched-off feature answers one shared message, "This feature is switched off on this server.", in all seven languages (new language key `feature-off`), and its subcommands are hidden from help and tab completion. Claims, stables, herd books, races, bets and training stay saved and work again when the switch is back on.
- Tab completion and help follow a switch at once, without registering the command again.
- Fixed: `/paddock course` worked while `races.enabled` was off; it now answers that the feature is switched off.
- Placeholders: the plugin registers its values with Vystorm Core under the namespace `paddock`: stable slots and stored animals, the training levels and the owner of the animal the player rides, the player's best time and place on a course, the course record and the number of ready courses. Examples: `%vystorm_paddock_stable_stored%` and `{paddock:race_best:Meadow}` (the player's best time on the course Meadow). `/vadmin placeholders paddock` lists them. A value of a switched-off feature is empty.
- The off messages of the herd book, races, betting and trade are now the shared message.
- README: the introduction comes first again, the compatibility line says what the build checks, and a broken character in the breeding score line was fixed.

## 1.17.0 — 2026-11-17

- Requires Vystorm Core 0.64.0 or newer. Update Core before you update this plugin.
- The order in which Vystorm plugins react to the same event is now set in one place, Vystorm Core (`event-order` in Core's `config.yml`). The protection of claimed animals (damage, mounting, leashing and use by strangers) now denies before other plugins act.
- License: GPL-3.0 from this version. Earlier versions stay under the MIT License.

## 1.16.1 — 2026-11-16

- Tab completion for the stake in `/paddock bet <rider> beat|miss <amount>` now suggests the minimum and maximum stake configured under `betting`.

## 1.16.0 — 2026-11-15

- Rebuild the stable, herd book and race course menus as Core Panels with paged lists, selected-entry details, stable search and sorting, race records and confirmed herd entry removal. All three original chest menus remain as fallbacks for players or Core versions without Panels; no item-transfer menus needed to stay chest-only.
- Translate the new panel controls and animal types into all seven supported languages.

## 1.15.1 — 2026-11-12

- Bet log: every settled race bet is written to `data/bet-log.csv` (course, rider, times, bettor, side, stake, payout). Winning "miss" bets by someone in the rider's party, or on a run the rider cancelled, are marked there, in the server log and to admins online (`vystormpaddock.admin`). Nothing is blocked – admins decide. Setting `betting.log`.

## 1.15.0 — 2026-11-12

- Race betting (needs a Vault economy): while a rider waits in a course's start circle, players nearby are told that bets are open and can bet whether the rider beats their own best time there (`/paddock bet <rider> beat|miss <amount>`; `/paddock bet` lists open books with the current odds). Leaving the circle starts the run and closes the bets. The pool minus a small house cut goes to the winning side by stake; with only one side everyone gets their stake back, and open bets are refunded when the run never starts. Riders cannot bet on themselves. Settings under `betting`, also in the first-run setup; permission `vystormpaddock.bet`.

## 1.14.0 — 2026-11-11

- Animal trade: `/paddock offer <player> [price]` offers the claimed animal you look at or ride to another player. They accept or decline with a click; a price is paid through Vault (no price = gift). The buyer becomes the owner, trusted players are cleared. With Vystorm Core 0.55.0 an offline seller finds the sale in their inbox.

## 1.13.0 — 2026-11-11

- Short tutorial in the main menu (/vmenu → Tutorials) in all seven languages.
- /paddock without arguments opens your stable.

## 1.12.0 — 2026-11-10

- First-run setup: when the plugin is installed for the first time, admins answer a few questions or take the recommended settings, with a preview before anything is saved (needs Vystorm Core 0.54.0 or newer).
- All settings, including extra configuration files, appear in Core's new `/vadmin config` menu.

## 1.11.0 — 2026-11-07

- Added animal training. Ride your own adult mount in Survival and use `/paddock train ride` or `/paddock train jump`. Riding records ground distance; jumping records completed jumps at least two blocks long and 0.6 blocks high, landing within one block of the takeoff height. `/paddock train status` shows both levels, partial progress and recovery time; `/paddock train stop` stops the exercise without losing saved progress.
- Added all seven languages, persistent progress, permission checks and focused regression tests. Existing Spigot/CraftBukkit and Paper paths remain supported.
- See `FEATURE_VALIDATION.md` for the tested build and native server flows.

## 1.10.0 - Spigot and CraftBukkit compatibility

- Require Vystorm Core 0.51.0 or newer.
- Use lossless native entity persistence through Core; preserve stored horses when a summon is cancelled or throws before spawning. Avoid duplicate stored copies after successful world insertion.
- Validation: 65 automated checks (0 skipped), plus combined startup, listener registration and Core diagnostics/help on official Spigot26.3 and CraftBukkit26.3.

## 1.9.0 (2026-11-06)

- Add complete French (`fr`), Brazilian Portuguese (`pt_br`), Italian (`it`) and Russian (`ru`) language bundles. Minecraft client locales and the Core language selector choose them automatically.
- Validate packaged language keys, placeholders, formatting and tutorial coverage in server-loader tests.

## 1.8.0 (2026-11-05)

- The stable browser has a sort button: oldest stored, newest stored, name, or animal type. Sorting applies before pagination and stays selected when changing pages or clearing a search. Selecting an animal still uses its stable ID. Includes English, German and Simplified Chinese labels.
- Fixed data loss when a stable file contains a non-section animal entry: the entry now survives subsequent saves and removal of other animals. A malformed `animals` root is rejected without modifying or deleting the file.

## 1.7.0 (2026-11-03)

- Runs on Paper 1.20.6 – 26.x. Java 21 bytecode and minimum API 1.20.6; requires Vystorm Core 0.48.0+ for runtime attribute and inventory compatibility.
- All Paddock features remain available on 1.20.6. Unknown animal icons fall back to a saddle. Minecraft entity data saved on newer versions cannot be downgraded; failed deserialization now preserves the stored entry.
- Added offline `compat1206` to `check` and runtime fallback tests against the real 1.20.6 API.

## 1.6.0 (2026-11-03)

- **Searchable stable browser**: `/paddock stable [search]` filters stored animals by name or English animal type. Browse 45 animals per page, see matching and total counts, and clear the search from the menu. All stored animals remain accessible even with more than 54 slots. Menu clicks resolve the displayed animal by ID, so a changed stable cannot summon a different animal. Includes English, German and Simplified Chinese texts.

## 1.5.0 (2026-11-02)

- **Horse comparison**: ride an ordinary horse, look at another and run `/paddock compare` to see estimated speed, jump height and maximum health side by side, with signed differences. Uses the existing `reach` setting and `vystormpaddock.use` permission. Includes German (`vergleichen`) and Simplified Chinese (`比较`) commands and messages.

## 1.4.0 (unreleased)

- **Resting in the stable**: animals heal while they stand in your stable, evenly over `stable-rest-minutes` (default 10) and fully after that. A horse you stored injured comes back healthier; the summon message shows how many hearts it regained. `0` switches the healing off.

## 1.3.0 (unreleased)

Needs Vystorm Core 0.45.0.

- Simplified Chinese (zh_cn) translation.
- `/paddock` now runs through Vystorm Core's command system: subcommands, help, tab completion and error messages in the player's language (`/paddock herbeirufen`, `/paddock strecke erstellen`, `/paddock 召唤` work next to the English names for everyone), a clickable `/paddock help` (`hilfe`, `帮助`), a "did you mean" for typos and an entry in `/vhelp`. New localized root commands `/pferdekoppel` (German) and `/马场` (Chinese) from the language files (`commands.paddock.*`); which languages are active is set server-wide in Core (`commands.localized-aliases`). `/paddock` and `/stable` and every English subcommand stay. The command is no longer declared in plugin.yml.

## 1.2.0 (2026-10-30)

- **Herd book** (`/paddock herd`, also in the Vystorm Core main menu `/vmenu`): a chest menu of all your claimed animals out in the world with world, coordinates, distance and when they were last seen. Left click shows the way with an arrow and the distance in the action bar, right click calls a loaded animal to you (same rules and cooldown as `/paddock call`), shift + right click removes a stale entry. Positions are recorded on claiming, dismounting, renaming, summoning and whenever a chunk with the animal loads or unloads, so animals claimed with older versions join the book on their own. One small file per player in `herd/`. Config: `herd-book.enabled`, `herd-book.track-seconds`.
- **Horse races** (`/paddock race`, also in `/vmenu`): time trials on horseback. Builders with `vystormpaddock.course` (op) lay out a course by riding it: `/paddock course create NAME` sets the start, `/paddock course point NAME` adds checkpoints, the last point is the finish. Riding out of the start circle starts the clock; checkpoints count in order, the next one glows for the rider, the action bar shows time and gate. Personal bests and a top 10 per course, server-wide announcement of new records. Getting off, teleporting or the time limit ends the run. All courses in `races.yml`. New permission `vystormpaddock.race` (everyone). Config: `races.enabled`, `races.max-minutes`, `races.default-radius`, `races.announce-records`, `races.show-checkpoints`.

### Fixed

- Dead, released or stored animals are also removed from the herd book while `herd-book.enabled` is false, so they no longer reappear when it is switched on again.
- A stabled animal whose stored data was damaged (for example after a hand edit of `stables/<player>.yml`) was hidden and then silently deleted from the file the next time the player stored or summoned an animal. It is now kept unchanged in the file, and the console names the entry once so it can be repaired.

## 1.1.0 (2026-10-29)

- Death notices now say where the animal died (block coordinates and world) and, if another player killed it, who did.
- `/paddock summon` without an argument summons your only stabled animal right away, or opens the stable menu if there are several. Tab completion for `/paddock summon` now offers animal names as well as numbers.

## 1.0.1 (2026-10-28)

- Registers itself for the Vystorm Core update check (Core 0.40.2+); older Cores are unaffected.

# Changelog

## 1.0.0 (2026-10-28)

- First release: claim on tame or by command, protection against riding, damage, leashing and inventory access by others, trust per animal, virtual stable with permission-based size, summon with cooldown, info with speed and jump height, death notice, English and German messages.
- Built on Vystorm Core: Core language system (`lang/en.yml`, `lang/de.yml`), in-game config editor (`/vadmin config`), Core task groups and atomic file writes.
- Stable menu, clickable list, mount on summon, `/paddock call`, `/paddock rename`, breeding score and pedigree, foals claimed automatically.
- Vystorm Pets compatibility: pets are protected for their pet owner but never claimed, stored or summoned by Paddock.
