# Vystorm Paddock

**Your horse stays yours.** Tame a horse, donkey, mule, llama, camel or undead horse and it is claimed for you: nobody else can ride it, hurt it, leash it or open its saddlebags. Put it into your virtual stable and summon it anywhere, saddle, armour, chest and name included.

- **Menus first**: `/paddock` opens the stable. Look at an animal or ride it and choose "Manage" to claim, rename, share, sell or release it; herd book and races are one click away. Every command below still works (also from command blocks and scripts), but help and tab completion list only `/paddock` for players.
- Claim on taming (automatic) or `/paddock claim` for animals you tamed before.
- Grant riding access per animal with `/paddock trust <player>`. New riders can mount with an empty hand. Earlier trust grants retain their original rights. Use `/paddock untrust <player> herd` to revoke access across your herd, including stored animals.
- `/paddock store` puts the animal you ride or look at into your stable, `/paddock list` shows it, `/paddock summon [number|name]` brings it back next to you (no argument: your only animal, or the stable menu; names tab-complete).
- Stable size per permission: `vystormpaddock.slots.<n>` (default 3), summon cooldown, worlds without summoning.
- Animals rest in the stable: they heal evenly while stored, fully after `stable-rest-minutes` (default 10).
- `/paddock info` shows owner, trusted players, health, speed in blocks/s and jump height.
- `/paddock compare` compares the ordinary horse you ride with another ordinary horse you look at within `reach`: estimated speed, jump height and maximum health, with signed differences (looked-at minus ridden). Useful for choosing breeding or racing horses; also `/pferdekoppel vergleichen` and `/马场 比较`. Uses `vystormpaddock.use`; no ownership required, just like info.
- Owners get a message with place and killer when their animal dies. Optional protection from all non-player damage.
- `/paddock stable` opens your stable as a chest menu, `/paddock list` entries are clickable, summoned animals carry you right away (with saddle).
- `/paddock call` whistles the animal you last rode to you, `/paddock rename NAME` names it without a name tag.
- Breeding: foals remember sire, dam and generation, every animal gets a breeding score from 0 to 100 from speed, jump and health; foals of two of your animals are yours automatically.
- Works next to Vystorm Pets: horses, donkeys, llamas and camels that are pets stay with Pets (taming, storing, summoning); Paddock just protects them for their owner and handles mules, trader llamas and undead horses.
- **Herd book**: `/paddock herd` lists every claimed animal you have out in the world – where it was last seen and how far away it is. Click to get an arrow to it, right click to call it over.
- **Horse races**: time trials with checkpoints, personal bests, a top 10 per course and record announcements. `/paddock race` opens the course list.
- **Race betting** (needs a Vault economy): while a rider waits in a course's start circle, players nearby bet with `/paddock bet <rider> beat|miss <amount>` whether the rider beats their own best time; `/paddock bet` lists open books. Unfinished stakes are refunded on restart. Failed credits are retried. After a crash during a provider call, staff can use the reference in `payments.yml` to find the timestamp, operation, account and amount to reconcile against Vault history. Settled bets go to `data/bet-log.csv` (`betting.log`).
- Ownership is stored on the animal itself, stables in one small file per player. No database; Vystorm Core is required.
- Texts in English, German, Simplified Chinese, French, Spanish, Brazilian Portuguese, Italian, Russian, Dutch, Polish, Indonesian, Japanese, Korean, Turkish, Vietnamese and Greek through the Vystorm Core language system; `config.yml` is editable in game with `/vadmin config`.
- Needs [Vystorm Core](https://www.spigotmc.org/resources/139848/) 0.91.0 or newer (free). What the build checks: Java 21 bytecode (`--release 21`), compiled against the Paper API 1.21.11 and, in `compat1206`, against Paper 1.20.6, with isolated tests against the 1.20.6 API. Use the Java version your server needs.
- Tested on Paper and Purpur 26.2, Paper 1.20.6 and Spigot 26.2.

## Animal trade (1.14.0)

`/paddock offer <player> [price]` sells or gifts the claimed animal you look at or ride; the other player accepts with a click (`/paddock accept`) or declines (`/paddock decline`). Prices use Vault.

## Animal training (1.11.0)

Ride your own adult mount in Survival and use `/paddock train ride` or `/paddock train jump`. Riding records ground distance; jumping records completed jumps at least two blocks long and 0.6 blocks high, landing within one block of the takeoff height. `/paddock train status` shows both levels, partial progress and recovery time; `/paddock train stop` stops the exercise without losing saved progress.

The defaults are 300 metres or 12 qualifying jumps per level, five levels and 60 seconds of shared recovery after an improvement. `training.*` controls these thresholds and the per-level bonuses. Training's own modifiers are capped at +0.05 movement speed and +0.15 jump strength in total, independent of the configured level count. Other plugins' attribute modifiers remain separate. Each animal keeps its progress, cooldown and permanent modifiers in its own persistent data, including stable storage and server restarts.

`vystormpaddock.train` defaults to true, but only the animal's owner can train it; trust and administrator bypass do not substitute for ownership. Pets-managed animals and disabled worlds are excluded. Unsupported attributes are rejected. Teleporting, dismounting, disconnecting, reloading or ten minutes ends the session. The existing race clock samples only opted-in riders; no additional repeating task or world scan is added. All messages and command help are available in all eight bundled languages.


## Stable browser

`/paddock stable [search]` opens a searchable stable with 36 animals per page and previous/next arrows. Search matches part of a name, a translated species label or an English animal type, case-insensitively (for example `Silver`, `donkey` or `skeleton horse`; underscores also work for types). The book shows total occupancy and the number of matches; the milk bucket clears the search. Click an animal to summon it under the usual world and cooldown rules. Searches do not change `/paddock list` or `/paddock summon` numbering.

German: `/pferdekoppel stall [Suchtext]`; Simplified Chinese: use the localized stable command or `/paddock stable [搜索内容]`. Uses `vystormpaddock.use` and the existing `stable-slots` / `vystormpaddock.slots.<n>` limits; no new config keys or data migration are required.

## Herd book

Lost your horse somewhere in the wild? `/paddock herd` (or the Vystorm Core main menu `/vmenu`) opens your herd book: one icon per claimed animal with world, coordinates, distance and when it was last seen.

- **Left click**: an arrow and the distance in your action bar lead you to the animal (to its live position if its area is loaded). `/paddock herd stop` ends it.
- **Right click**: calls a loaded animal to you – same rules and cooldown as `/paddock call`.
- **Shift + right click**: removes an entry (e.g. an animal that died while nobody was near).
- **Shift + left click** (on a screen: the "Trusted riders" button): the trusted riders of a loaded animal, with a remove button each and "Trust a player" (Vystorm Core's player picker with Core 0.71.0 or newer, else a typed name). The same as `/paddock trust|untrust <player>` without looking at the animal.
- The chest button opens your stable.

Positions are noted when an animal is claimed, dismounted, renamed or summoned and whenever its chunk loads or unloads – animals claimed with older versions join the book by themselves. One small file per player in `plugins/VystormPaddock/herd/`.

```yaml
herd-book:
  enabled: true
  track-seconds: 120   # how long the arrow keeps pointing
  max-animals: 200     # most animals one player's book keeps; the longest unseen drop out first
```

## Horse races

Time trials on horseback with checkpoints, personal bests and records.

**Build a course** (permission `vystormpaddock.course`, op by default): stand at the start and run `/paddock course create NAME`, ride the track and run `/paddock course point NAME` at every checkpoint – the last point is the finish (start and finish may be the same place for a loop). `/paddock course undo|radius|reset|delete NAME` fixes mistakes, changes the size of the circles (1–16 blocks), clears the times or removes the course. Adding or removing points clears the times. Give a new course a display name with `/paddock course create ID DISPLAY NAME`. Change an existing display name with `/paddock course label ID DISPLAY NAME`. Correct a single personal best with `/paddock course reset ID RIDER` (name or UUID). Radius changes with existing records and individual corrections archive the prior standings under `race-archive/`.

**Race**: `/paddock race` (or `/vmenu`) lists the courses with record and your best time; a click shows the start and the top 10. Mount at the start and choose the join link or type `/paddock race join NAME`. Leaving the circle starts the clock; pass the checkpoints in order (the next one glows for you), the action bar shows time and gate. Getting off, teleporting or the time limit ends the run, `/paddock race stop` too. Use `/paddock alerts records` or `/paddock alerts bets` to toggle record announcements or nearby betting invitations. Courses and times are stored in `plugins/VystormPaddock/races.yml`.

```yaml
races:
  enabled: true
  max-minutes: 10          # longer runs are cancelled
  default-radius: 4        # circle size of new courses
  announce-records: true
  show-checkpoints: true   # particles at the next checkpoint
```

### Race rankings (1.19.0)

With Vystorm Core 0.67.0 or newer the plugin offers two rankings from the best times in `races.yml` (offline riders included; only courses with a start and a finish count):

| Source id | Counts |
| --- | --- |
| `paddock:race-records` | Courses on which a rider holds the record |
| `paddock:courses-finished` | Courses a rider has finished at least once |

Vystorm Boards 1.21.0 or newer shows them on a board; put a text element above as heading:

```yaml
elements:
  - {type: text, text: "<gold>Record holders", x: 16, y: 12, size: 22}
  - {type: top, source: "paddock:race-records", x: 16, y: 48, width: 480, rows: 10, highlight: true}
```

Placeholders, with `<key>` = `race-records` or `courses-finished` and `<n>` = 1 to 100: `%vystorm_paddock_top_<key>_<n>_name%`, `%vystorm_paddock_top_<key>_<n>_value%` (formatted in the viewer's language; `_raw` for the plain number), `%vystorm_paddock_rank_<key>%` and `%vystorm_paddock_value_<key>%` for the viewer (`-` if none). Short form in Vystorm texts: `{paddock:top_race-records:1:name}`, `{paddock:rank_courses-finished}`. `/vadmin placeholders rankings` lists them. Switch: `rankings.enabled` (also off while `races.enabled` is off). With an older Core the plugin offers no rankings and works as before.

## Area flags

With Vystorm Protect and Core 0.74.0 or newer, the **Plugins** section of an area's menu can turn off individual Paddock features. Global feature switches still apply.

| Flags | Where they apply |
|---|---|
| `animal-protection`, `environment-protection` | At the claimed animal when Paddock would prevent a player's action or environmental damage. |
| `auto-claim`, `claim-foals` | At the animal being tamed or the newborn foal. Pedigree recording is independent. |
| `stable-store`, `stable-summon`, `call-animal` | At the player storing, summoning or calling an animal. |
| `horse-races`, `horse-training` | At the rider. Entering a denied area ends the time trial or training session. Wagers on an interrupted trial are refunded. |
| `race-betting` | At the player placing a bet. |

## Switches

Every feature has an on/off switch in `config.yml` (listed in Vystorm Core's `/vadmin features`, applied without a restart on current Core versions; all on by default except `protect-from-environment` and `call-across-worlds`, which shipped off): `claims.enabled` (the whole plugin), `auto-claim-on-tame`, `protect-from-environment`, `trust.enabled`, `region-members.enabled` (members of an Estates plot or Protect area use the owner's animals there, Core 0.88.2), `stable.enabled`, `stable-menu.enabled`, `stable-rest.enabled`, `mount-on-summon`, `info.enabled`, `death-notices.enabled`, `call.enabled`, `call-across-worlds`, `rename.enabled`, `breeding-records.enabled`, `claim-foals`, `pets-protection.enabled`, `herd-book.enabled`, `races.enabled`, `races.course-editor.enabled`, `races.announce-records`, `races.show-checkpoints`, `betting.enabled`, `betting.log`, `training.enabled`, `trade.enabled`, `rankings.enabled` (the race rankings below), `tutorial.enabled`. A switched-off feature answers "This feature is switched off on this server."; a command whose own switch is on but which needs another one names that switch (`/paddock course` and `/paddock bet` need `races.enabled`, the stable menu needs `stable.enabled`); claims, stables, herd books, races and training stay saved.

## Placeholders

With Vystorm Core 0.65.0 the plugin registers the namespace `paddock` (server thread; empty while the feature is switched off): `stable_slots`, `stable_stored` (kept for five seconds, it reads the stable file), `mount_speed_level`, `mount_jump_level`, `mount_owner`, `race_best`, `race_rank`, `race_record` (each with a course name) and `race_courses`. Examples: `%vystorm_paddock_stable_stored%` and `{paddock:race_best:Meadow}` (the player's best time on the course Meadow). `/vadmin placeholders paddock` lists them.

## Permissions

| | |
|---|---|
| `vystormpaddock.use` | claim, store, summon, herd book, horse comparison, searchable stable browser (everyone) |
| `vystormpaddock.trade` | offer, accept and decline animal sales or gifts (everyone) |
| `vystormpaddock.bet` | place race bets (everyone) |
| `vystormpaddock.train` | train an owned adult mount (everyone) |
| `vystormpaddock.race` | ride time trials (everyone) |
| `vystormpaddock.course` | create and edit race courses (op) |
| `vystormpaddock.slots.<n>` | stable size |
| `vystormpaddock.bypass` | manage every animal, no cooldown (op) |
| `vystormpaddock.admin` | `/paddock reload` (op) |

## Building

`./gradlew build` → `build/libs/VystormPaddock-<version>.jar`

Compatibility uses Core's attribute and inventory adapters. No Paddock feature is disabled on 1.20.6. Animals absent from the server use a saddle menu icon. Serialized animals from newer Minecraft versions cannot be downgraded; failed deserialization keeps the stable entry intact.

Build with JDK 25 and `-PvystormCoreJar=<Core-0.65.0-or-newer.jar>`. `check` includes `compat1206` (Java 21 compilation against the 1.20.6 API) and isolated legacy API tests. Override the default local library directory with `-Ppaper1206Libraries=<path/to/1.20.6/libraries>`; the directory must contain the Paper API and its libraries.

## License

Copyright (c) 2026 Esoren / Vystorm

Versions after 1.16.1 are licensed under the GNU General Public License v3.0 (GPL-3.0), see [LICENSE](LICENSE).
Version 1.16.1 and earlier were released under the MIT License ([LICENSE-MIT-until-1.16.1.txt](LICENSE-MIT-until-1.16.1.txt)) and stay available under those terms.

## Support

Questions, bug reports and update news: [Vystorm Discord](https://discord.gg/U9DK6Huv7z)
