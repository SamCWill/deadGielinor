"""Build a catalog only from explicitly reviewed wiki discovery decisions."""

import argparse
import json
import re
import sys
from pathlib import Path

from catalog_sources import PET_CATEGORY, SOURCE_CATEGORIES


class ReviewError(Exception):
    pass


# The wiki tags these as scenery, but they are characters or creatures.
SCENERY_CHARACTERS = {
    "Awowogei", "Bank buffalo", "Ceril Carnillean", "Death (NPC)", "Eric", "Galvek", "Grimgnash", "Hank",
    "Juna", "Knight (Sir Gerry)", "Marv", "Molanisk", "Rachel", "Sarah (Temple Trekking)", "Wilf",
}


# These have NPC IDs but are not someone: a person, a creature or an object that has come to life.
NOT_CHARACTERS = {
    # Objects and scenery
    "A pile of broken glass", "Abyssal axon", "Abyssal portal", "Ana in a barrel", "Axe (Bloodwood tree)",
    "Banana (Sea charting)", "Barricade", "Bench (What Lies Below)", "Blasted ore (NPC)", "Blood Totem",
    "Bobbing fossil", "Boulder (Mac)", "Boulder (Tombs of Amascut)", "Boulder (Viyeldi caves)",
    "Boulder (Wilderness God Wars Dungeon)", "Cauldron (The Dagon'hai)", "Cave Scenery",
    "Cerebral pathbreaker", "Cerebral pathfinder", "Chair (The Slug Menace)",
    "Chest (The Fractured Archive)", "Combat dummy", "Combat stone (NPC, clay)",
    "Combat stone (NPC, limestone)", "Combat stone (NPC, marble)", "Crate (Gertrude's Cat)",
    "Crust of ice", "Door-support", "Dragon egg (Scrambled!)", "Egg (Dagannoth)", "Egg (Tombs of Amascut)",
    "Energy focus", "Fake man", "Flowering bush", "Flying papers", "Fox trap", "Furnace grate",
    "Glowing crystal", "Grave", "Hangman game (NPC)", "Hazelmere's hat", "Healing totem", "Ice Totem", "Iceberg (scenery)", "Innocent-looking key", "Jaguar egg", "Jig cart",
    "Jug (Tombs of Amascut)", "Large egg", "Miniature chaotic clouds", "Monolith", "Mystery fruit",
    "Obelisk (Tombs of Amascut)", "Oddskull (NPC)", "Ogre boat", "Ornate undead combat dummy",
    "Pay-dirt (NPC)", "Pile of bones", "Portal (Pest Control)", "Portal (wighted leech)",
    "Pyramid block (Agility Pyramid)", "Ritual circle", "Shadow Totem", "Skullball", "Smoke Totem",
    "Starflower (scenery)", "Strange Device (Tale of the Righteous)", "Strange bush", "Strange plant",
    "Sword (Ezekiel)", "Target", "Terror dog statue", "Thistle (Trollheim)", "Totem (Phosani's Nightmare)",
    "Totem (The Nightmare)", "Trolley (Saradomin)", "Trolley (empty)", "Trolley (king)",
    "Undead combat dummy", "Unfinished Beehive", "Wild Beehive",
    # Attacks and hazards
    "Blood Cloud", "Bloody Wave", "Burning Orb", "Crusher (Penguin Agility Course)", "Demonic rift",
    "Earth spell (NPC)", "Earthen shield", "Energy Siphon", "Fire (Royal Titans)",
    "Fire Wave (Judge of Yama)", "Fire spell (NPC)", "Floating Column", "Frozen Orb", "Frozen weapons",
    "Icicles (Royal Titans)", "Lightning cloud (Tempoross)", "Loading crane",     "Looming shadow",
    "Orb of Darkness", "Orb of Lightning", "Palm of Resourcefulness", "Poison gas cloud",
    "Resonance crystal", "Sand storm", "Shadow (Crashed Star)", "Shadow Rift", "Snow (Wintertodt)",
    "Spin Blades", "Storm Cloud", "Storm cloud (Zanaris)", "Tornado", "Tornado (Blue Moon)",
    "Tornado (Corrupted Gauntlet)", "Tornado (The Gauntlet)", "Tsunami", "Unstable Orb", "Unstable ice",
    "Void Rift", "Void Vine", "Volatile earth", "Water spell (NPC)", "Wave (Tombs of Amascut)",
    "Web (Verzik Vitur)", "Wind spell (NPC)",
    # The player's own summons and disguises
    "Ancient monkey", "Bearded gorilla", "Chinchompa chum", "Current duck", "Ghost (Soul Wars)",
    "Ghost (Tombs of Amascut)", "Gorilla (NPC)", "Greater ghostly thrall", "Greater skeletal thrall",
    "Greater zombified thrall", "Imp (Castle Wars)", "Large zombie monkey", "Lesser ghostly thrall",
    "Lesser skeletal thrall", "Lesser zombified thrall", "Medium ninja monkey", "Rabbit (Castle Wars)",
    "Racoon buddy", "Sheep (Castle Wars)", "Skeleton Mage (Bone Seed)", "Small ninja monkey",
    "Small zombie monkey", "Squirrel friend", "Superior ghostly thrall", "Superior skeletal thrall",
    "Superior zombified thrall",
}


# Body parts with a wiki page of their own are unlocked with their boss.
BOSS_PARTS = {
    "Core": "Tumeken's Warden",  # Shared with Elidinis' Warden, which is in the same group.
    "Dark energy core": "Corporeal Beast",
    "Enormous Tentacle": "Kraken",
    "Respiratory system": "Abyssal Sire",
    "Tail (The Leviathan)": "The Leviathan",
    "Tentacle (Abyssal Sire)": "Abyssal Sire",
    "Tentacle (The Whisperer)": "The Whisperer",
    "Vardorvis' Head": "Vardorvis",
    "Zebak's Tail": "Zebak",
}


# Refought versions of an NPC with a page of their own are unlocked with the original.
COPY_SUFFIX = re.compile(r" \((?:Nightmare Zone|PvM Arena)\)$")


def is_object(title, categories):
    """Objects, hazards, summons and museum displays have NPC IDs but are not unlocks."""
    if title in NOT_CHARACTERS or title.endswith(("(Blast Furnace)", " display")):
        return True
    return title not in SCENERY_CHARACTERS and any(category.endswith(("scenery", "Scenery"))
                                                   for category in categories)


def valid_page_id(value):
    return isinstance(value, int) and not isinstance(value, bool) and 0 < value <= 9_223_372_036_854_775_807


def historical_aliases(groups, history):
    parent = {}

    def find(page_id):
        parent.setdefault(page_id, page_id)
        root = page_id
        while parent[root] != root:
            root = parent[root]
        while parent[page_id] != page_id:
            next_page = parent[page_id]
            parent[page_id] = root
            page_id = next_page
        return root

    def join(page_ids):
        page_ids = iter(page_ids)
        first = next(page_ids)
        for page_id in page_ids:
            parent[find(page_id)] = find(first)

    for page_ids in history.values():
        join(page_ids)
    for page_ids in groups.values():
        join(page_ids)

    owners = {}
    for root in groups:
        component = find(root)
        if component in owners and owners[component] != root:
            raise ReviewError("Previously grouped wiki pages were split; a reviewed state migration is required")
        owners[component] = root

    aliases = {root: set() for root in groups}
    for page_id in list(parent):
        owner = owners.get(find(page_id))
        if owner is not None:
            aliases[owner].add(page_id)
    return aliases


def apply_groups(entries, grouping, pages):
    """Combine the root pages named by each group into one unlock.

    entries maps a root page ID to its merged page IDs. Returns the individuals in each grouped
    unlock and its name, keyed by the surviving root.
    """
    if grouping is None:
        return {}, {}
    if grouping.get("schemaVersion") != 1:
        raise ReviewError("Unsupported groups schema")
    individuals, names, used = {}, {}, set()
    for group in grouping["groups"]:
        name = group["name"]
        if not isinstance(name, str) or not name.strip() or name in names.values():
            raise ReviewError(f"Missing or repeated group name: {name!r}")
        roots = []
        for page in group["pages"]:
            page_id = page["pageId"]
            if page_id not in entries or pages[page_id]["title"] != page["title"]:
                raise ReviewError(f"Group {name} names a page that is not an unlock: {page['title']}")
            if page_id in used:
                raise ReviewError(f"Page is in more than one group: {page['title']}")
            used.add(page_id)
            roots.append(page_id)
        if len(roots) < 2:
            raise ReviewError(f"Group needs at least two pages: {name}")
        root = min(roots)
        individuals[root] = {page_id: entries.pop(page_id) for page_id in sorted(roots)}
        entries[root] = [page_id for merged in individuals[root].values() for page_id in merged]
        names[root] = name
    return individuals, names


def build_catalog(snapshot, review, previous=None, grouping=None):
    if (type(snapshot.get("schemaVersion")) is not int or snapshot["schemaVersion"] != 1
            or type(review.get("schemaVersion")) is not int or review["schemaVersion"] != 1
            or not valid_page_id(snapshot.get("extractorVersion"))
            or not valid_page_id(review.get("extractorVersion"))
            or snapshot["extractorVersion"] != review.get("extractorVersion")):
        raise ReviewError("Unsupported snapshot or review schema")
    if snapshot.get("sourceCategories") != list(SOURCE_CATEGORIES) or not snapshot.get("pages"):
        raise ReviewError("Snapshot is missing required source categories or pages")
    if any(not valid_page_id(page["pageId"]) for page in snapshot["pages"]):
        raise ReviewError("Invalid snapshot page ID")
    pages = {page["pageId"]: page for page in snapshot["pages"]}
    if len(pages) != len(snapshot["pages"]):
        raise ReviewError("Duplicate page IDs in snapshot")
    decisions = {}
    for decision in review["decisions"]:
        page_id = decision["pageId"]
        if not valid_page_id(page_id) or page_id in decisions or page_id not in pages:
            raise ReviewError(f"Duplicate or unknown review page: {page_id}")
        if decision.get("revisionId") != pages[page_id]["revisionId"]:
            raise ReviewError(f"Stale review for page {page_id}")
        if decision.get("title") != pages[page_id]["title"]:
            raise ReviewError(f"Renamed page requires review: {page_id}")
        if decision.get("categories") != pages[page_id]["categories"]:
            raise ReviewError(f"Changed categories require review for page {page_id}")
        if not isinstance(decision.get("include"), bool):
            raise ReviewError(f"Missing include decision for page {page_id}")
        if not isinstance(decision.get("reviewReason"), str) or not decision["reviewReason"].strip():
            raise ReviewError(f"Missing review reason for page {page_id}")
        decisions[page_id] = decision
    missing = sorted(set(pages) - set(decisions))
    if missing:
        raise ReviewError(f"{len(missing)} pages lack review decisions")

    page_ids_by_title = {page.get("title"): page_id for page_id, page in pages.items()}
    groups = {}
    for page_id, decision in decisions.items():
        if not decision["include"] or is_object(pages[page_id].get("title", ""),
                                                pages[page_id].get("categories", [])):
            continue
        if PET_CATEGORY in pages[page_id]["categories"]:
            raise ReviewError(f"Pets cannot be unlocks; exclude page {page_id}")
        if "idVariants" not in pages[page_id]:
            raise ReviewError(f"Missing variant context for page {page_id}; refresh the snapshot")
        if not isinstance(pages[page_id].get("title"), str) or not pages[page_id]["title"].strip():
            raise ReviewError(f"Invalid article title for page {page_id}")
        boss = BOSS_PARTS.get(pages[page_id]["title"])
        root = page_ids_by_title.get(boss) if boss else decision.get("mergeInto", page_id)
        original = page_ids_by_title.get(COPY_SUFFIX.sub("", pages[page_id]["title"]))
        if original != page_id and original in decisions and decisions[original]["include"]:
            root = decisions[original].get("mergeInto", original)
        if not valid_page_id(root) or root not in decisions or not decisions[root]["include"]:
            raise ReviewError(f"Invalid merge target for page {page_id}")
        if decisions[root].get("mergeInto", root) != root:
            raise ReviewError(f"Merge target must be a root page: {root}")
        if not isinstance(decision.get("freeToPlay"), bool):
            raise ReviewError(f"Missing free-to-play decision for page {page_id}")
        ids = decision.get("npcIds")
        if not isinstance(ids, list) or not ids or any(
                isinstance(npc_id, bool) or not isinstance(npc_id, int)
                or npc_id < 0 or npc_id > 2_147_483_647
                for npc_id in ids):
            raise ReviewError(f"Invalid NPC IDs for page {page_id}")
        if len(set(ids)) != len(ids):
            raise ReviewError(f"Duplicate NPC IDs for page {page_id}")
        reason = decision.get("overrideReason", "")
        if not set(ids).issubset(pages[page_id]["npcIds"]) and (
                not isinstance(reason, str) or not reason.strip()):
            raise ReviewError(f"Unextracted IDs need an override reason for page {page_id}")
        groups.setdefault(root, []).append(page_id)
    individuals, group_names = apply_groups(groups, grouping, pages)

    result = []
    npc_owner = {}
    for root in sorted(groups):
        members = sorted(groups[root])
        ids = set()
        for page_id in members:
            ids.update(decisions[page_id]["npcIds"])
        for npc_id in ids:
            if npc_id in npc_owner:
                raise ReviewError(f"NPC ID {npc_id} belongs to multiple entries")
            npc_owner[npc_id] = root
        entry = {
            "pageId": root,
            "name": group_names.get(root, pages[root]["title"]),
            "npcIds": sorted(ids),
            "freeToPlay": any(decisions[page_id]["freeToPlay"] for page_id in members),
            "wikiPages": [{"pageId": member, "title": pages[member]["title"],
                           "revisionId": pages[member]["revisionId"]} for member in members],
        }
        if root in individuals:
            entry["members"] = sorted(({"pageId": member, "name": pages[member]["title"]}
                                       for member in individuals[root]), key=lambda member: member["name"])
        result.append(entry)
    if not result:
        raise ReviewError("Reviewed catalog is empty")
    history = {}
    old_page_metadata = {}
    if previous is not None:
        if type(previous.get("schemaVersion")) is not int or previous["schemaVersion"] != 1:
            raise ReviewError("Unsupported previous catalog schema")
        old_history = previous.get("idHistory")
        if old_history is None:
            old_history = [
                {"npcId": npc_id, "pageIds": [page["pageId"] for page in entry["wikiPages"]]}
                for entry in previous["entries"] for npc_id in entry["npcIds"]
            ]
        for item in old_history:
            npc_id = item["npcId"]
            page_ids = item["pageIds"]
            if (npc_id in history or not isinstance(npc_id, int) or isinstance(npc_id, bool)
                    or npc_id < 0 or npc_id > 2_147_483_647 or not page_ids
                    or any(not valid_page_id(page_id) for page_id in page_ids)):
                raise ReviewError("Invalid previous ID history")
            history[npc_id] = set(page_ids)
        for entry in previous["entries"]:
            entry_pages = {page["pageId"] for page in entry["wikiPages"]}
            if len(entry_pages) != len(entry["wikiPages"]) or entry_pages.intersection(old_page_metadata):
                raise ReviewError("Duplicate previous wiki page")
            for page in entry["wikiPages"]:
                old_page_metadata[page["pageId"]] = page
            for npc_id in entry["npcIds"]:
                if npc_id not in history or not entry_pages.issubset(history[npc_id]):
                    raise ReviewError("Previous catalog has incomplete ID history")
    aliases = historical_aliases(groups, history)
    for entry in result:
        root = entry["pageId"]
        current_pages = {page["pageId"]: page for page in entry["wikiPages"]}
        entry["wikiPages"] = [
            current_pages[page_id] if page_id in current_pages
            else {**old_page_metadata.get(page_id, {"pageId": page_id}), "historical": True}
            for page_id in sorted(aliases[root])
        ]
    for npc_id, root in npc_owner.items():
        pages_for_id = aliases[root]
        if npc_id in history and not history[npc_id].intersection(pages_for_id):
            raise ReviewError(f"NPC ID {npc_id} was reassigned; a reviewed state migration is required")
        history.setdefault(npc_id, set()).update(pages_for_id)
    return {
        "schemaVersion": 1,
        "entries": result,
        "idHistory": [{"npcId": npc_id, "pageIds": sorted(page_ids)}
                      for npc_id, page_ids in sorted(history.items())],
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--snapshot", required=True, type=Path)
    parser.add_argument("--review", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--previous", type=Path,
                        help="Previously published catalog, to detect ID reuse")
    parser.add_argument("--groups", type=Path,
                        help="Pages that share one unlock (data/groups.json)")
    args = parser.parse_args()
    try:
        with args.snapshot.open(encoding="utf-8") as source:
            snapshot = json.load(source)
        with args.review.open(encoding="utf-8") as source:
            review = json.load(source)
        previous = None
        if args.previous:
            with args.previous.open(encoding="utf-8") as source:
                previous = json.load(source)
        grouping = None
        if args.groups:
            with args.groups.open(encoding="utf-8") as source:
                grouping = json.load(source)
        catalog = build_catalog(snapshot, review, previous, grouping)
        with args.output.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(catalog, output, ensure_ascii=False, indent=2)
            output.write("\n")
    except (OSError, KeyError, TypeError, ValueError, ReviewError) as error:
        print(f"Catalog build failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
