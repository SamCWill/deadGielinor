"""Summarize discovery issues without treating wiki categories as exclusions."""

import argparse
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

EVENT_CATEGORY = re.compile(
    r"category:.*(?:deadman|league|christmas|halloween|easter|birthday|april fools)", re.IGNORECASE)
SPECIAL_VERSION = re.compile(
    r"\b(?:deadman|leagues?|speedrun(?:ning)?|fresh start|tournament|beta|seasonal|"
    r"christmas|halloween|easter|birthday|historical)\b", re.IGNORECASE)
MECHANIC_NAME = re.compile(
    r"\b(?:ore|fishing spot|portal|projectile|minecart|trap|boulder|barrier)\b", re.IGNORECASE)
COMPANION_CATEGORY = re.compile(r"\b(?:pets?|thralls?)\b", re.IGNORECASE)


def report(snapshot):
    if snapshot.get("schemaVersion") != 1 or snapshot.get("extractorVersion") is None:
        raise ValueError("Unsupported snapshot schema")
    flags = defaultdict(list)
    ids = defaultdict(list)
    pages = snapshot["pages"]
    for page in pages:
        page_id = page["pageId"]
        if not page["infoboxCount"]:
            flags["missingInfobox"].append(page_id)
        if not page["npcIds"]:
            flags["noNumericNpcIds"].append(page_id)
        if page["unparsedIdFields"]:
            flags["unparsedIdFields"].append(page_id)
        if any(EVENT_CATEGORY.search(category) for category in page["categories"]):
            flags["eventOrModeCategoryHint"].append(page_id)
        if any(variant["removal"] or SPECIAL_VERSION.search(variant["version"])
               or "hist" in variant["value"].lower() for variant in page["idVariants"]):
            flags["specialOrHistoricalVariantHint"].append(page_id)
        if "Category:Non-interactive characters" in page["categories"]:
            flags["nonInteractiveHint"].append(page_id)
        if "Category:Discontinued content" in page["categories"]:
            flags["discontinuedHint"].append(page_id)
        if MECHANIC_NAME.search(page["title"]):
            flags["possibleMechanicHint"].append(page_id)
        if any(COMPANION_CATEGORY.search(category) for category in page["categories"]):
            flags["possibleCompanionHint"].append(page_id)
        for npc_id in page["npcIds"]:
            ids[npc_id].append(page_id)
    collisions = [{"npcId": npc_id, "pageIds": sorted(page_ids)}
                  for npc_id, page_ids in sorted(ids.items()) if len(page_ids) > 1]
    return {
        "pageCount": len(pages),
        "pagesWithNumericNpcIds": sum(bool(page["npcIds"]) for page in pages),
        "flagCounts": {name: len(page_ids) for name, page_ids in sorted(flags.items())},
        "flaggedPageIds": {name: sorted(page_ids) for name, page_ids in sorted(flags.items())},
        "sharedNpcIds": collisions,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--snapshot", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    try:
        with args.snapshot.open(encoding="utf-8") as source:
            snapshot = json.load(source)
        result = report(snapshot)
        with args.output.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(result, output, ensure_ascii=False, indent=2)
            output.write("\n")
        print(f"Pages: {result['pageCount']}; shared IDs: {len(result['sharedNpcIds'])}")
        for name, count in result["flagCounts"].items():
            print(f"{name}: {count}")
    except (OSError, KeyError, TypeError, ValueError) as error:
        print(f"Review report failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
