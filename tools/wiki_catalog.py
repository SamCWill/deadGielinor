"""Discover wiki NPC pages for later human review; this does not publish a catalog."""

import argparse
import email.utils
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

import mwparserfromhell

from catalog_sources import SOURCE_CATEGORIES

API_URL = "https://oldschool.runescape.wiki/api.php"
USER_AGENT = "DeadGielinorCatalog/0.1 (RuneLite plugin catalog research)"
CATEGORIES = SOURCE_CATEGORIES
EXTRACTOR_VERSION = 2
ID_FIELD = re.compile(r"^id\d*$", re.IGNORECASE)
NUMERIC_ID = re.compile(r"^\d+$")
HISTORICAL_ID = re.compile(r"^hist\d+$", re.IGNORECASE)
MAX_RETRY_WAIT = 60


class WikiError(Exception):
    pass


def retry_wait(value, fallback):
    if not value:
        return fallback
    if value.isdigit():
        return int(value)
    try:
        date = email.utils.parsedate_to_datetime(value)
        if date is None or date.tzinfo is None:
            return fallback
        return max(0, date.timestamp() - time.time())
    except (TypeError, ValueError, OverflowError):
        return fallback


class WikiClient:
    def __init__(self, min_interval=1.0):
        self.min_interval = min_interval
        self.last_request = 0.0

    def query(self, params):
        params = dict(params, format="json", formatversion="2", maxlag="5")
        url = API_URL + "?" + urllib.parse.urlencode(params)
        for attempt in range(4):
            delay = self.min_interval - (time.monotonic() - self.last_request)
            if delay > 0:
                time.sleep(delay)
            request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            self.last_request = time.monotonic()
            try:
                with urllib.request.urlopen(request, timeout=45) as response:
                    result = json.load(response)
            except urllib.error.HTTPError as error:
                if error.code not in (429, 500, 502, 503, 504) or attempt == 3:
                    raise WikiError(f"Wiki HTTP error: {error.code}") from error
                retry_after = error.headers.get("Retry-After")
                wait = retry_wait(retry_after, 2 ** (attempt + 1))
                if wait > MAX_RETRY_WAIT:
                    raise WikiError(f"Wiki requested a retry after {wait:.0f} seconds; try again later") from error
                time.sleep(wait)
                continue
            except (urllib.error.URLError, TimeoutError, ValueError) as error:
                raise WikiError(f"Wiki request failed: {error}") from error
            if "error" in result:
                error = result["error"]
                if error.get("code") == "maxlag" and attempt < 3:
                    time.sleep(2 ** (attempt + 1))
                    continue
                raise WikiError(f"Wiki API error: {error.get('code')}: {error.get('info')}")
            return result
        raise WikiError("Wiki request exhausted retries")


def extract_ids(source):
    ids = set()
    uncertain = []
    variants = []
    infoboxes = 0
    for template in mwparserfromhell.parse(source).filter_templates(recursive=True):
        name = str(template.name).strip().lower().replace("_", " ")
        if name not in ("infobox npc", "infobox monster"):
            continue
        infoboxes += 1
        fields = {str(param.name).strip().lower(): str(param.value).strip()
                  for param in template.params}
        for parameter in template.params:
            field = str(parameter.name).strip()
            if not ID_FIELD.fullmatch(field):
                continue
            value = str(parameter.value).strip()
            suffix = field[2:]
            variant = {
                "field": field,
                "value": value,
                "version": fields.get("version" + suffix, fields.get("version", "")),
                "removal": fields.get("removal" + suffix, fields.get("removal", "")),
                "members": fields.get("members" + suffix, fields.get("members", "")),
            }
            variants.append(variant)
            parsed = mwparserfromhell.parse(value)
            for comment in parsed.filter_comments(recursive=False):
                parsed.remove(comment)
            pieces = [part.strip() for part in str(parsed).split(",")]
            if parsed.filter_templates(recursive=True):
                uncertain.append({"field": field, "value": value})
                continue
            unknown = False
            for piece in pieces:
                if NUMERIC_ID.fullmatch(piece):
                    ids.add(int(piece))
                elif not HISTORICAL_ID.fullmatch(piece) and piece:
                    unknown = True
            if unknown:
                uncertain.append({"field": field, "value": value})
    return sorted(ids), uncertain, infoboxes, variants


def category_page_ids(client):
    pages = set()
    for category in CATEGORIES:
        category_pages = set()
        continuation = {}
        while True:
            response = client.query({
                "action": "query", "list": "categorymembers",
                "cmtitle": category, "cmnamespace": "0", "cmtype": "page",
                "cmlimit": "max", **continuation,
            })
            category_pages.update(item["pageid"] for item in response["query"]["categorymembers"])
            continuation = response.get("continue")
            if not continuation:
                break
        if not category_pages:
            raise WikiError(f"Source category returned no pages: {category}")
        pages.update(category_pages)
    return sorted(pages)


def discover(client, previous=None):
    cached = {}
    if previous is not None:
        if previous.get("schemaVersion") != 1 or previous.get("sourceCategories") != list(CATEGORIES):
            raise WikiError("Previous snapshot has an incompatible format")
        if previous.get("extractorVersion") != EXTRACTOR_VERSION:
            previous = None
        else:
            for page in previous["pages"]:
                if page["pageId"] in cached:
                    raise WikiError("Previous snapshot contains duplicate page IDs")
                cached[page["pageId"]] = page
    page_ids = category_page_ids(client)
    if not page_ids:
        raise WikiError("Both source categories returned no pages; refusing incomplete output")
    output = []
    for offset in range(0, len(page_ids), 50):
        batch = page_ids[offset:offset + 50]
        pages = {}
        continuation = {}
        while True:
            response = client.query({
                "action": "query", "pageids": "|".join(map(str, batch)),
                "prop": "categories|revisions", "cllimit": "max",
                "rvprop": "ids|size" if previous is not None else "ids|size|content",
                "rvslots": "main",
                **continuation,
            })
            for page in response["query"]["pages"]:
                page_id = page["pageid"]
                current = pages.setdefault(page_id, {"categories": []})
                current["title"] = page["title"]
                current["categories"].extend(
                    category["title"] for category in page.get("categories", [])
                )
                if "revisions" in page:
                    current["revision"] = page["revisions"][0]
            continuation = response.get("continue")
            if not continuation:
                break
        if set(pages) != set(batch):
            raise WikiError(f"Incomplete page response near offset {offset}")
        changed = []
        if previous is not None:
            for page_id in batch:
                revision = pages[page_id].get("revision")
                old = cached.get(page_id)
                if (not revision or not old or old.get("revisionId") != revision["revid"]
                        or "idVariants" not in old):
                    changed.append(page_id)
            if changed:
                response = client.query({
                    "action": "query", "pageids": "|".join(map(str, changed)),
                    "prop": "revisions", "rvprop": "ids|size|content", "rvslots": "main",
                })
                content_pages = {page["pageid"]: page for page in response["query"]["pages"]}
                if set(content_pages) != set(changed):
                    raise WikiError(f"Incomplete changed-page response near offset {offset}")
                for page_id in changed:
                    revisions = content_pages[page_id].get("revisions", [])
                    if not revisions or revisions[0]["revid"] != pages[page_id]["revision"]["revid"]:
                        raise WikiError(f"Page changed during discovery: {pages[page_id]['title']}")
                    pages[page_id]["revision"] = revisions[0]
        for page_id in batch:
            page = pages[page_id]
            revision = page.get("revision")
            if not revision:
                raise WikiError(f"Missing revision for {page['title']}")
            if previous is not None and page_id not in changed:
                old = cached[page_id]
                ids, uncertain = old["npcIds"], old["unparsedIdFields"]
                infoboxes, variants = old["infoboxCount"], old["idVariants"]
            else:
                if "content" not in revision.get("slots", {}).get("main", {}):
                    raise WikiError(f"Missing page content for {page['title']}")
                ids, uncertain, infoboxes, variants = extract_ids(revision["slots"]["main"]["content"])
            output.append({
                "pageId": page_id,
                "title": page["title"],
                "revisionId": revision["revid"],
                "sourceBytes": revision["size"],
                "categories": sorted(set(page["categories"])),
                "npcIds": ids,
                "unparsedIdFields": uncertain,
                "infoboxCount": infoboxes,
                "idVariants": variants,
                "reviewStatus": "pending",
            })
        print(f"Discovered {min(offset + len(batch), len(page_ids))}/{len(page_ids)} pages",
              file=sys.stderr, flush=True)
    return {"schemaVersion": 1, "extractorVersion": EXTRACTOR_VERSION,
            "sourceCategories": list(CATEGORIES), "pages": output}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=Path,
                        help="New output file; existing files are never overwritten")
    parser.add_argument("--previous", type=Path,
                        help="Previous discovery snapshot for incremental content fetching")
    args = parser.parse_args()
    if args.output.exists():
        parser.error(f"Output already exists: {args.output}")
    try:
        previous = None
        if args.previous:
            with args.previous.open(encoding="utf-8") as source:
                previous = json.load(source)
        snapshot = discover(WikiClient(), previous)
        with args.output.open("x", encoding="utf-8", newline="\n") as output:
            json.dump(snapshot, output, ensure_ascii=False, indent=2)
            output.write("\n")
    except (WikiError, OSError, KeyError, TypeError, ValueError) as error:
        print(f"Catalog discovery failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
