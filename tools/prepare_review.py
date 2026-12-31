"""Prepare review decisions, retaining unchanged decisions from a prior review."""

import argparse
import json
import sys
from pathlib import Path

from catalog_sources import PET_CATEGORY, PET_EXCLUSION_REASON
from review_report import report, SPECIAL_VERSION


def prepare(snapshot, previous=None):
    if snapshot.get("schemaVersion") != 1 or snapshot.get("extractorVersion") is None:
        raise ValueError("Unsupported snapshot schema")
    previous_decisions = {}
    if previous:
        if previous.get("schemaVersion") != 1:
            raise ValueError("Unsupported review schema")
        if previous.get("extractorVersion") == snapshot["extractorVersion"]:
            for decision in previous["decisions"]:
                page_id = decision["pageId"]
                if page_id in previous_decisions:
                    raise ValueError(f"Duplicate prior review page: {page_id}")
                previous_decisions[page_id] = decision
    analysis = report(snapshot)
    flags_by_page = {}
    for reason, page_ids in analysis["flaggedPageIds"].items():
        for page_id in page_ids:
            flags_by_page.setdefault(page_id, []).append(reason)
    for collision in analysis["sharedNpcIds"]:
        for page_id in collision["pageIds"]:
            flags_by_page.setdefault(page_id, []).append("sharedNpcId")
    decisions = []
    seen = set()
    for page in sorted(snapshot["pages"], key=lambda item: item["pageId"]):
        page_id = page["pageId"]
        if page_id in seen:
            raise ValueError(f"Duplicate snapshot page: {page_id}")
        seen.add(page_id)
        metadata = {key: page[key] for key in ("pageId", "title", "revisionId", "categories")}
        old = previous_decisions.get(page_id)
        reasons = sorted(set(flags_by_page.get(page_id, [])))
        suggestion = {
            "include": True if not reasons else None,
            "npcIds": page["npcIds"],
            "freeToPlay": None,
            "reviewHints": reasons,
        }
        free_categories = {"Category:Free-to-play NPCs", "Category:Free-to-play monsters"}
        if (free_categories.intersection(page["categories"])
                and any(variant["members"].strip().lower() == "no"
                        and variant["value"].strip().isdigit()
                        and int(variant["value"].strip()) in page["npcIds"]
                        and not variant["removal"]
                        and not SPECIAL_VERSION.search(variant["version"])
                        for variant in page["idVariants"])):
            suggestion["freeToPlay"] = True
        if old is not None and all(old.get(key) == value for key, value in metadata.items()):
            decisions.append({**old, "suggestion": suggestion})
        elif PET_CATEGORY in page["categories"]:
            suggestion["include"] = False
            decisions.append({**metadata, "include": False, "reviewReason": PET_EXCLUSION_REASON,
                              "suggestion": suggestion})
        else:
            decisions.append({**metadata, "include": None, "suggestion": suggestion})
    return {"schemaVersion": 1, "extractorVersion": snapshot["extractorVersion"],
            "decisions": decisions}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--snapshot", required=True, type=Path)
    parser.add_argument("--previous", type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    try:
        with args.snapshot.open(encoding="utf-8") as source:
            snapshot = json.load(source)
        previous = None
        if args.previous:
            with args.previous.open(encoding="utf-8") as source:
                previous = json.load(source)
        review = prepare(snapshot, previous)
        with args.output.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(review, output, ensure_ascii=False, indent=2)
            output.write("\n")
    except (OSError, KeyError, TypeError, ValueError) as error:
        print(f"Review preparation failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
