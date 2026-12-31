import json
import unittest
from pathlib import Path

from build_catalog import NOT_CHARACTERS, is_object


class ReviewDataTest(unittest.TestCase):
    def test_every_excluded_title_names_a_reviewed_page(self):
        root = Path(__file__).resolve().parent.parent
        review = json.loads((root / "data" / "wiki-review.json").read_text(encoding="utf-8"))
        self.assertEqual(set(), NOT_CHARACTERS - {entry["title"] for entry in review["decisions"]})

    def test_packaged_catalog_matches_explicitly_reviewed_decisions(self):
        root = Path(__file__).resolve().parent.parent
        review = json.loads((root / "data" / "wiki-review.json").read_text(encoding="utf-8"))
        resource = root / "src" / "main" / "resources" / "dead-gielinor-catalog.json"
        catalog = json.loads(resource.read_text(encoding="utf-8"))
        approved = {entry["pageId"]: entry for entry in review["decisions"]
                    if entry["include"] and not is_object(entry["title"], entry["categories"])}
        catalog_pages = set()
        for entry in catalog["entries"]:
            pages = entry["wikiPages"]
            ids = set()
            for page in pages:
                if page.get("historical"):
                    self.assertNotIn(page["pageId"], approved)
                    continue
                decision = approved[page["pageId"]]
                self.assertEqual(decision["revisionId"], page["revisionId"])
                self.assertEqual(decision["title"], page["title"])
                catalog_pages.add(page["pageId"])
                ids.update(decision["npcIds"])
            self.assertEqual(ids, set(entry["npcIds"]))
            self.assertEqual(any(approved[page["pageId"]]["freeToPlay"]
                                 for page in pages if not page.get("historical")),
                             entry["freeToPlay"])
        self.assertEqual(set(approved), catalog_pages)
        groups = json.loads((root / "data" / "groups.json").read_text(encoding="utf-8"))["groups"]
        self.assertEqual({group["name"]: {page["pageId"] for page in group["pages"]} for group in groups},
                         {entry["name"]: {member["pageId"] for member in entry["members"]}
                          for entry in catalog["entries"] if "members" in entry})


if __name__ == "__main__":
    unittest.main()
