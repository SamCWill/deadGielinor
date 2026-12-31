"""Export and import explicit catalog review decisions as CSV."""

import argparse
import csv
import json
import sys
from pathlib import Path
from urllib.parse import quote

from prepare_review import prepare
from review_report import report


FIELDS = [
    "pageId", "title", "revisionId", "extractorVersion", "wikiUrl", "categories", "variantContext", "reviewHints",
    "sharedNpcIds",
    "suggestedIds", "suggestedFreeToPlay", "include", "npcIds", "freeToPlay", "mergeInto",
    "reviewReason", "overrideReason",
]
LEGACY_FIELDS = [field for field in FIELDS if field != "sharedNpcIds"]


def safe_text(value):
    text = str(value)
    if text.startswith(("\t", "\r", "\n")) or text.lstrip().startswith(("=", "+", "-", "@")):
        return "'" + text
    return text


def export_csv(snapshot, review, output, pending_only=False, limit=None):
    if limit is not None and (not pending_only or limit <= 0):
        raise ValueError("A positive limit requires pending-only export")
    prepared = prepare(snapshot, review)
    pages = {page["pageId"]: page for page in snapshot["pages"]}
    shared = {}
    for collision in report(snapshot)["sharedNpcIds"]:
        for page_id in collision["pageIds"]:
            shared.setdefault(page_id, []).append({
                "npcId": collision["npcId"],
                "otherPages": [
                    {"pageId": other_id, "title": pages[other_id]["title"]}
                    for other_id in collision["pageIds"] if other_id != page_id
                ],
            })
    writer = csv.DictWriter(output, fieldnames=FIELDS, lineterminator="\n")
    writer.writeheader()
    count = 0
    for decision in prepared["decisions"]:
        if pending_only and decision.get("include") is not None:
            continue
        if limit is not None and count >= limit:
            break
        page = pages[decision["pageId"]]
        suggestion = decision["suggestion"]
        row = {
            "pageId": decision["pageId"],
            "title": safe_text(decision["title"]),
            "revisionId": decision["revisionId"],
            "extractorVersion": snapshot["extractorVersion"],
            "wikiUrl": "https://oldschool.runescape.wiki/w/" + quote(page["title"].replace(" ", "_")),
            "categories": json.dumps(page["categories"], ensure_ascii=False),
            "variantContext": json.dumps(page["idVariants"], ensure_ascii=False),
            "reviewHints": ", ".join(suggestion["reviewHints"]),
            "sharedNpcIds": json.dumps(shared.get(decision["pageId"], []), ensure_ascii=False),
            "suggestedIds": ", ".join(map(str, suggestion["npcIds"])),
            "suggestedFreeToPlay": format_bool(suggestion["freeToPlay"]),
            "include": format_bool(decision.get("include")),
            "npcIds": ", ".join(map(str, decision.get("npcIds", []))),
            "freeToPlay": format_bool(decision.get("freeToPlay")),
            "mergeInto": decision.get("mergeInto", ""),
            "reviewReason": safe_text(decision.get("reviewReason", "")),
            "overrideReason": safe_text(decision.get("overrideReason", "")),
        }
        writer.writerow(row)
        count += 1


def format_bool(value):
    if value is None:
        return ""
    if not isinstance(value, bool):
        raise ValueError("Review boolean is invalid")
    return "yes" if value else "no"


def parse_bool(value, field, allow_pending=False):
    normalized = value.strip().lower()
    if not normalized and allow_pending:
        return None
    if normalized in ("yes", "true"):
        return True
    if normalized in ("no", "false"):
        return False
    raise ValueError(f"{field} must be yes or no" + (" or blank" if allow_pending else ""))


def user_text(value):
    if value.startswith("'") and safe_text(value[1:]) == value:
        return value[1:]
    return value


def parse_decision(row, extracted_ids, page_id):
    """Validate one row's editable columns and return its decision fields."""
    include = parse_bool(row["include"], "include", allow_pending=True)
    decision = {"include": include}
    if include is None:
        return decision
    reason = user_text(row["reviewReason"]).strip()
    if not reason:
        raise ValueError(f"Review reason is required for page {page_id}")
    decision["reviewReason"] = reason
    if not include:
        return decision
    parts = [part.strip() for part in row["npcIds"].split(",")]
    if not parts or any(not part.isascii() or not part.isdigit() for part in parts):
        raise ValueError(f"Explicit numeric NPC IDs are required for page {page_id}")
    ids = [int(part) for part in parts]
    if any(npc_id > 2_147_483_647 for npc_id in ids):
        raise ValueError(f"NPC ID exceeds the supported range for page {page_id}")
    if len(set(ids)) != len(ids):
        raise ValueError(f"Duplicate NPC ID for page {page_id}")
    override = user_text(row["overrideReason"]).strip()
    if not set(ids).issubset(extracted_ids) and not override:
        raise ValueError(f"Unextracted IDs require an override reason for page {page_id}")
    decision["npcIds"] = ids
    decision["freeToPlay"] = parse_bool(row["freeToPlay"], "freeToPlay")
    merge = row["mergeInto"].strip()
    if merge:
        if not merge.isascii() or not merge.isdigit() or int(merge) <= 0:
            raise ValueError(f"Invalid merge target for page {page_id}")
        decision["mergeInto"] = int(merge)
    if override:
        decision["overrideReason"] = override
    return decision


def check_review_change(original, updated, allow_review_changes):
    fields = ("include", "npcIds", "freeToPlay", "mergeInto", "reviewReason", "overrideReason")
    if (not allow_review_changes and original.get("include") is not None
            and any(original.get(field) != updated.get(field) for field in fields)):
        raise ValueError(f"Existing review changed for page {original['pageId']}; "
                         "export a fresh CSV or explicitly allow review changes")


def import_csv(snapshot, review, source, allow_partial=False, allow_review_changes=False):
    if allow_partial and review is None:
        raise ValueError("Partial import requires an existing review")
    if allow_partial and allow_review_changes:
        raise ValueError("Partial imports cannot change previously reviewed pages")
    prepared = prepare(snapshot, review)
    pages = {page["pageId"]: page for page in snapshot["pages"]}
    decisions = {decision["pageId"]: decision for decision in prepared["decisions"]}
    reader = csv.DictReader(source)
    if reader.fieldnames not in (FIELDS, LEGACY_FIELDS):
        raise ValueError("CSV columns have changed")
    seen = set()
    for row in reader:
        if None in row or any(value is None for value in row.values()):
            raise ValueError("Malformed CSV row")
        try:
            page_id = int(row["pageId"])
        except ValueError as error:
            raise ValueError("Invalid page ID") from error
        if page_id in seen or page_id not in pages:
            raise ValueError(f"Duplicate or unknown page: {page_id}")
        seen.add(page_id)
        page = pages[page_id]
        if row["title"] not in (page["title"], safe_text(page["title"])) \
                or row["revisionId"] != str(page["revisionId"]):
            raise ValueError(f"Page title or revision changed: {page_id}")
        if (row["extractorVersion"] != str(snapshot["extractorVersion"])
                or json.loads(row["categories"]) != page["categories"]
                or json.loads(row["variantContext"]) != page["idVariants"]):
            raise ValueError(f"Page categories or extraction changed: {page_id}")
        decision = decisions[page_id]
        if allow_partial and decision.get("include") is not None:
            raise ValueError(f"Page is already reviewed; export a fresh batch: {page_id}")
        original = dict(decision)
        parsed = parse_decision(row, page["npcIds"], page_id)
        for key in ("npcIds", "freeToPlay", "mergeInto", "reviewReason", "overrideReason"):
            decision.pop(key, None)
        decision.update(parsed)
        check_review_change(original, decision, allow_review_changes)
    if not seen:
        raise ValueError("CSV contains no review rows")
    if not allow_partial and seen != set(pages):
        raise ValueError(f"CSV is missing {len(set(pages) - seen)} pages")
    return prepared


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("export", "import"))
    parser.add_argument("--snapshot", required=True, type=Path)
    parser.add_argument("--review", type=Path)
    parser.add_argument("--input", type=Path, help="Edited CSV to import")
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--pending-only", action="store_true", help="Export only pending pages")
    parser.add_argument("--limit", type=int, help="Maximum pending pages to export")
    parser.add_argument("--allow-partial", action="store_true",
                        help="Import a batch of pending pages without replacing other decisions")
    parser.add_argument("--allow-review-changes", action="store_true",
                        help="Allow a full import to change existing reviewed decisions")
    args = parser.parse_args()
    try:
        if args.action == "import" and not args.input:
            raise ValueError("--input is required when importing")
        if args.action == "export" and args.input:
            raise ValueError("--input is only used when importing")
        if args.action == "import" and (args.pending_only or args.limit is not None):
            raise ValueError("--pending-only and --limit are only used when exporting")
        if args.action == "export" and (args.allow_partial or args.allow_review_changes):
            raise ValueError("Import options cannot be used when exporting")
        if args.limit is not None and (not args.pending_only or args.limit <= 0):
            raise ValueError("A positive limit requires pending-only export")
        if args.allow_partial and not args.review:
            raise ValueError("Partial import requires an existing review")
        if args.allow_partial and args.allow_review_changes:
            raise ValueError("Partial imports cannot change previously reviewed pages")
        snapshot = json.loads(args.snapshot.read_text(encoding="utf-8"))
        review = json.loads(args.review.read_text(encoding="utf-8")) if args.review else None
        if args.action == "export":
            with args.output.open("x", encoding="utf-8-sig", newline="") as output:
                export_csv(snapshot, review, output, args.pending_only, args.limit)
        else:
            with args.input.open(encoding="utf-8-sig", newline="") as source:
                result = import_csv(snapshot, review, source, args.allow_partial, args.allow_review_changes)
            with args.output.open("x", encoding="utf-8", newline="\n") as output:
                json.dump(result, output, ensure_ascii=False, indent=2)
                output.write("\n")
    except (OSError, KeyError, TypeError, ValueError, csv.Error) as error:
        print(f"CSV review failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
