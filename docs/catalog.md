# How the unlock list is made

This is how the list of unlockable NPCs is generated, why pages are left out of
it, and how NPCs are grouped. Counts describe the packaged catalog.

## Overview

```
OSRS Wiki
  |  tools\wiki_catalog.py        download candidate pages
  v
wiki-discovery.json               6,145 pages
  |  tools\prepare_review.py      one decision per page
  v
data\wiki-review.json             5,186 included, 959 excluded
  |  tools\build_catalog.py       automatic filters and merges
  |  + data\groups.json           shared unlocks (hand-edited)
  v
src\main\resources\dead-gielinor-catalog.json
                                  2,476 unlocks, 4,984 pages, 11,230 NPC IDs
```

Nothing is published automatically. A page is only unlockable after an explicit
decision, and the build stops if any discovered page lacks one.

## 1. Discovery

`tools\wiki_catalog.py` lists every article directly in `Category:Monsters` and
`Category:Non-player characters`. Pages found only in other categories or in
subcategories are not discovered. For each page it records the title, revision,
categories, and the numeric IDs in the `id` fields of its `Infobox NPC` and
`Infobox Monster` templates. Values it cannot read are listed for review, and
historical (`hist...`) IDs are ignored.

The tool waits at least a second between requests, batches pages, honors
`Retry-After`, and with `--previous` downloads content only for changed pages.

## 2. Review

`tools\prepare_review.py` creates a decision for each page. It adds hints (no
ID, discontinued, event category, shared ID, and so on), but hints never approve
or reject a page. The one automatic decision is that `Category:Pets` pages are
excluded. A person decides everything else, and records a reason.

### What an unlock is

The plugin hides NPCs, and a roll brings one back. That sets two tests:

1. **It exists in the permanent main game.** `spec.md` excludes temporary,
   event and mode-only NPCs. An unlock that can never be seen is a wasted roll.
2. **It is someone**: a person, a creature, or an object that has come to life.
   The game also uses NPCs for doors, crates and tornadoes. "Resurrecting" one is
   unrewarding.

### Pages excluded by review (959)

The reason for each page is in `data\wiki-review.json` (`reviewReason`).

| Pages | What | Why |
| ---: | --- | --- |
| 567 | No numeric NPC ID | The plugin identifies NPCs by ID, so there is nothing to hide or restore. These include overview pages ("Non-player character") and many old event and Deadman, Leagues or beta pages. |
| 110 | `Category:Pets` | Pets belong to a player rather than the world, and your own follower is always shown. |
| 93 | Discontinued content | No longer in the game: retired events, league and tournament NPCs, removed monsters such as the Bloodthirsty variants, and random event NPCs that no longer appear. |
| 83 | Wiki's "information from game APIs or cache" category | Checked by the reviewer. Known from game data but not met in game: unused, test and debug NPCs (Debug Man, Combat Test), one-off LANScape or event spawns, historical versions, and similar. |
| 43 | `Category:Breach monsters` | Deadman breach spawns and boss variants. The ordinary bosses are unlocks. |
| 19 | Holiday and seasonal NPCs | Christmas, Halloween and similar, including Death (Halloween), Jack Frost and the 2026 Christmas event. Only present during their event. |
| 15 | `Category:Tutorial Island` | The challenge starts after leaving the island, which cannot be revisited. |
| 10 | `Category:Deadman Mode` | Exist only on Deadman worlds. |
| 8 | Unused NPCs | Titled "(unused)": in the game files but not in the game. |
| 3 | Echo bosses | Leagues only. |
| 2 | League NPCs | League Navigator and Minion (NPC). |
| 2 | No name in game | Moss warrior and Warrior of Murahs have a null NPC name. |
| 4 | Individual cases | Punching bag (Sailing beta) was never accessible; Guardian thrall belongs to Grid Master; Demon butler (Butler's Bell) is a league summon; Archibald is an edge case excluded by the reviewer. |

Exceptions, decided deliberately:

- Nigel and Gelin are in the Deadman Mode category but are included.
- Event and league NPCs that are still in the permanent game are included, for
  example Leagues Tutor, Scrubfoot, the fireflies and several dogs.
- Vannaka is included with his Slayer master ID only, not his Tutorial Island
  Combat Instructor ID. Zanik also lists only some of her page's IDs.

A category is a clue, not a rule. When new pages appear in these categories,
decide them on the two tests above.

### Pages the builder leaves out (202)

These are marked included in the review, but `is_object` in
`tools\build_catalog.py` drops them, so they are never hidden. They fail the
"someone" test.

| Group | Examples | Why |
| --- | --- | --- |
| Objects and scenery | Crates, chairs, totems, eggs, combat dummies, barriers, Blast Furnace ores, pages the wiki tags as scenery | Furniture and props that happen to be NPCs. |
| Attacks and hazards | Tornadoes, boss projectiles and orbs, spell effects, falling ice | Parts of a fight. Hiding them would make the fight unfair, and they are not characters. |
| Summons and disguises | Thralls, monkey greegree forms, Castle Wars transformations | These are the player, or the player's own summon. |
| Museum displays | Every "... display" page | Exhibits, not inhabitants. |

Titles are listed in `NOT_CHARACTERS`. A title ending in `(Blast Furnace)` or
` display`, or a wiki category ending in "scenery", is also dropped.
`SCENERY_CHARACTERS` keeps the real characters that the wiki tags as scenery,
such as Juna and Death.

Things that look borderline and are **kept** because they are alive or animated:
the Boulder and Icicle monsters, Bones (NPC), fireflies, attacking plants, House
(Berty), Mist, fishing spots, Sailing sea encounters and hunter creatures.

### Merged into another unlock

These keep their IDs but are not unlocks of their own:

- Boss body parts with a page of their own (`BOSS_PARTS`), such as Vardorvis'
  Head, unlock with the boss, so that a fight is never half visible. The two
  Wardens share a Core.
- `(Nightmare Zone)` and `(PvM Arena)` copies unlock with the original.
- Reviewed duplicates (`mergeInto`): Temple Trekking Tentacle and Head into
  Swamp creature, an Osman disguise into Osman, Peeve into Ghost (Wilderness),
  Vefari into Weave, and the Phosani totem into the Nightmare totem.

Two pages that claim the same NPC ID stop the build until one is merged,
excluded or narrowed.

## 3. Grouping

`data\groups.json` lists 1,114 shared unlocks. The other 1,362 unlocks are a
single page (or a page with its merged parts).

| Pages in the unlock | 1 | 2 | 3 | 4 | 5 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Unlocks | 1,362 | 327 | 388 | 269 | 130 |

**Why group.** Most single named NPCs are obscure, and unlocking one feels like
a wasted roll. A few neighbours together feel like restoring a part of the world.
A monster page already stands for many spawns, and a boss is rewarding alone.

**Why there is no rarity.** With small groups every unlock is worthwhile, so all
locked unlocks are equally likely.

### Rules

1. Two to five pages. Go larger only if there is no logical way to split.
2. Group by **location** first: the same building, street, district, camp or
   village. Use map coordinates, location text and the page itself. Within a
   place, split by job, family or role.
3. Then by shared quest, minigame, activity or theme, for NPCs with no usable
   location. If several quests apply, the prerequisite quest wins (Pierre is with
   Murder Mystery, not King's Ransom).
4. Ordinary shopkeepers, bankers and tutors are grouped with their neighbours.
5. Variants of one character belong together.
6. The first page listed is the best known. A group's name says the place or
   theme, and is never "Miscellaneous".

Examples that shaped the rules: Falador's bar staff (Tina, Emily, Kaylee)
together; Mazion with the other people of Entrana; Jethick with West Ardougne's
citizens; Brugsen Bursen with the Grand Exchange; Lofu with the Temple of
Marimbo.

### What unlocks alone

- Bosses, Slayer masters and skill cape sellers.
- A few iconic characters or major services (Juna, Perdu, Ice Queen, Kovac,
  Stranger, Abomination, Hespori (A Night at the Theatre), Death, Kolodion,
  Fragment of Seren, Uri).
- Attackable creature types, such as chickens. Each page is already a species.
- Fishing spots, except the open-sea boat spots, which form two groups.
- Non-combat creatures found at four or more sites, which are widespread and
  familiar.
- Creatures with no suitable neighbour.

### How the current groups were drafted

Named NPCs were grouped region by region with AI assistance, from each page's
text, coordinates and region, following the rules above. The drafts were checked
so that every page appeared exactly once, then reviewed. Non-combat creature and
role pages (no combat level and not a monster) were then grouped by their most
common wiki spawn site, or by activity if they have none, split by combat level
into at most five. A lone page was paired with another within 80 tiles in the
same region.

There is no script that regenerates the groups: `data\groups.json` is the source
of truth and is edited by hand. A new NPC unlocks alone until it is added.

## 4. Updating

A GitHub Actions workflow (`.github\workflows\wiki-update.yml`) runs discovery
weekly and uploads the snapshot, review, report and CSV. To update the catalog:

```powershell
# 1. Download changes and carry decisions forward
.\.venv\Scripts\python.exe tools\wiki_catalog.py --previous wiki-discovery.json --output new-discovery.json
.\.venv\Scripts\python.exe tools\prepare_review.py --snapshot new-discovery.json --previous data\wiki-review.json --output new-review.json

# 2. Decide the pending pages
.\.venv\Scripts\python.exe tools\review_csv.py export --snapshot new-discovery.json --review new-review.json --pending-only --output wiki-review.csv
.\.venv\Scripts\python.exe tools\review_gui.py wiki-review.csv
.\.venv\Scripts\python.exe tools\review_csv.py import --snapshot new-discovery.json --review new-review.json --input wiki-review.csv --allow-partial --output reviewed.json
Move-Item -Force reviewed.json data\wiki-review.json
Move-Item -Force new-discovery.json wiki-discovery.json

# 3. Edit data\groups.json if wanted, then build and test
.\.venv\Scripts\python.exe tools\build_catalog.py --snapshot wiki-discovery.json --review data\wiki-review.json --groups data\groups.json --previous src\main\resources\dead-gielinor-catalog.json --output new-catalog.json
Move-Item -Force new-catalog.json src\main\resources\dead-gielinor-catalog.json
.\.venv\Scripts\python.exe -m unittest discover -s tools -p "test_*.py"
.\gradlew.bat test
```

If no pages are pending, skip the `review_gui.py` and import steps and move
`new-review.json` to `data\wiki-review.json` instead. Delete `new-review.json`
and `wiki-review.csv` afterwards.

Things to know:

- **Any edit to a wiki page makes it pending again.** A decision is carried
  forward only if the page's ID, title, revision and categories are all
  unchanged, so a long gap between updates means many pages to re-confirm. The
  previous decision is in the old `data\wiki-review.json`.
- **The review matches one snapshot.** Rebuilding needs the
  `wiki-discovery.json` it was reviewed against. It is not committed
  (`.gitignore`), so keep a copy; without it, pages edited since the review must
  be reviewed again before the next build.
- **Always pass `--previous` after release.** Players' unlocks are saved by page
  ID. The builder keeps those IDs, rejects an NPC ID that moves to an unrelated
  page, and refuses to split a published group. Adding to a group or merging
  groups is allowed, and anyone who unlocked any part keeps the whole group.
  Leave it out only while unreleased, after removing a group or a member.
- **Retitled or excluded pages** must be updated in `data\groups.json` too, or
  the build reports the group entry.
- **Name lists** in `tools\build_catalog.py` (`NOT_CHARACTERS`, `BOSS_PARTS`,
  `SCENERY_CHARACTERS`) match exact titles. Add new objects, hazards and boss
  parts there.

## File formats

`data\wiki-review.json` has `schemaVersion`, the snapshot's `extractorVersion`,
and `decisions`. Each decision holds the snapshot's `pageId`, `title`,
`revisionId` and `categories`, a boolean `include` and a `reviewReason`.
Included pages also need `npcIds` and a `freeToPlay` boolean. `mergeInto` names
the page ID of another included page. IDs that were not extracted need an
`overrideReason`.

`data\groups.json` has `schemaVersion` and `groups`, each a unique `name` and at
least two `pages` (`pageId` and `title`). A page can be in one group only.
