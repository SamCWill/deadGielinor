# Dead Gielinor

Dead Gielinor is a RuneLite challenge plugin. Catalogued NPCs are hidden until
you resurrect them with rolls earned from levels, quests, achievement diaries
and combat achievements. The packaged catalog holds 2,476 unlocks covering 4,984
NPCs reviewed from the Old School RuneScape Wiki; NPCs outside it remain visible. It has had
limited testing in a live game.

The challenge is an honor system. Hiding an NPC is visual only: it can still
attack, cannot be clicked, and may leave other traces. Friends and party members
are shown by default while other players are hidden. The local follower is
shown; other pets and thralls with unknown ownership are hidden. Another
visibility plugin can independently hide entities Dead Gielinor shows.

Pets are never unlocks, and your own follower is always shown. Objects and
scenery, attacks and hazards, your own summons and disguises, and museum
displays are not unlocks either, so they stay visible. Boss body parts are part
of their boss's unlock. [How the unlock list is made](docs/catalog.md) explains
what is left out and why.

### Groups

Most single named NPCs share one unlock with one to four others, such as the
Werewolves of Canifis, and so do many non-combat creatures. A roll resurrects
every member at once. A group's catalog card shows how many NPCs it holds; click
it to see each of them. Searching for a member's name finds the group.

Every locked unlock, group or single NPC, is equally likely to be rolled.

Progress is stored locally per account in `.runelite\plugin-data\dead-gielinor`.
Progress earned elsewhere is credited when the account next logs in here,
but unlocks and history do not synchronize across installations.
Roll results are saved before the reveal; an interrupted reveal remains in
the account's unlock history. The challenge pauses on the login screen, while
hopping, and on non-main-game worlds.

### Earning points

The first unlocks cost one point each; later unlocks cost two. Set the number
of one-point unlocks in the sidebar: **1,500** is the suggested easy setting,
**1,000** is medium (the default), and **500** is hard. For this catalog, those
settings require 3,452, 3,952, and 4,452 points respectively to unlock
everything. You can enter a custom threshold from 0 to 10,000. The setting is
shared across accounts on the same RuneLite installation.

The threshold counts groups and individual unlocks alike. Changing it affects
future purchases only: previous unlocks keep their original price. Existing
profiles retain their unlocks and count previous purchases as one point each.
The sidebar shows your available points and the next unlock's price.

| Completion | Points |
| --- | --- |
| Skill level gained (Hitpoints counts from 10) | 1 |
| Quest point | 1 |
| Achievement diary task: Easy / Medium / Hard / Elite | 1 / 2 / 3 / 4 |
| Combat achievement task: Easy / Medium / Hard / Elite | 1 / 2 / 3 / 4 |
| Combat achievement task: Master / Grandmaster | 5 / 6 |

Existing completions count, and each is rewarded once. Hover over the point count
in the sidebar to see how many points each kind of completion has earned.
**Reset progress** credits all current completions again.

**Open catalog** in the sidebar shows an in-game window of NPC cards. Locked
NPCs appear as silhouettes. Use the All, Unlocked, Locked and History tabs, the
F2P toggle, and the page buttons or mouse wheel. Click the search bar to filter
by name; Enter or Escape stops typing. Escape or **X** closes the window.
**Resurrect NPC** raises the NPC from a summoning circle in the middle of the
screen, where it stays until you click or press Escape. Before it appears,
silhouettes flicker above the circle, including the winner's own. Once 20 or
more other NPC pictures are cached, all the other silhouettes come from the
cache.

Pictures are not bundled. Enable **Download NPC pictures** in the plugin
configuration to download them from the OSRS Wiki as needed. Requests disclose
your IP address, NPC wiki page IDs and requested image names to the wiki and
its image hosts. Previously downloaded pictures can still be shown when downloads
are off. The plugin keeps them in `.runelite\plugin-data\dead-gielinor\images`,
so each is downloaded once. Existing users must enable the new setting to resume
downloads. WebP pictures cannot be read, so another picture from the
page's infobox is used where there is one. The infobox picture is also preferred
when the page's main picture is a GIF, which is often a scene from the article.
NPCs without a usable picture are
remembered with a `.nopicture` file and not looked up again; network errors are
retried after five minutes.
Pages flicked past quickly are not downloaded. Delete the folder to fetch fresh
pictures, or turn off **Download NPC pictures** to stop downloading. The artwork
belongs to Jagex.

## Development

```powershell
.\gradlew.bat test    # Java tests
.\gradlew.bat run     # RuneLite with the plugin loaded

python -m venv .venv
$env:WITH_EXTENSION = "0"
.\.venv\Scripts\python.exe -m pip install -r tools\requirements.txt
.\.venv\Scripts\python.exe -m unittest discover -s tools -p "test_*.py"
```

The plugin loads `src\main\resources\dead-gielinor-catalog.json`, which is built
from reviewed wiki pages (`data\wiki-review.json`) and hand-edited groups
(`data\groups.json`). [How the unlock list is made](docs/catalog.md) covers the
pipeline, the exclusion and grouping rules, and how to update the catalog.

### Review tool

`tools\review_gui.py wiki-review.csv` edits an exported review CSV in a desktop
window. Filter or search the pages, fill in the decision, then press Ctrl+Enter
to apply it and move on, and Ctrl+S to write the CSV. The app edits the file in
place and applies the same per-row checks as the importer; merge targets and ID
collisions are checked by the catalog builder.

**Choose category...** opens a searchable list of wiki categories with page
counts; clicking a category in a page's details filters by it too. To decide
many pages at once, select them (Ctrl+click, Shift+click, or Ctrl+A for every
page shown) and press **Include selected** or **Exclude selected**. You are asked
for one review reason, and before any opposite decision is overwritten. Bulk
includes use the suggested NPC IDs and mark a page free-to-play only if the wiki
suggests it. Pets and pages without IDs are skipped.

In the CSV, leave `include` blank to keep a page pending. For a reviewed page,
enter `yes` or `no` and a `reviewReason`. Included pages also require `npcIds`
and a `freeToPlay` yes/no decision; record an unknown free-to-play status as
`no`. Do not remove rows or edit the source metadata columns. The
`sharedNpcIds` column lists other pages that share an ID.

The importer rejects changes to decisions already made unless given
`--allow-review-changes`, so an old spreadsheet cannot silently undo newer
reviews.
