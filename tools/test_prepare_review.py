import unittest

from build_catalog import ReviewError, build_catalog
from prepare_review import prepare
from test_build_catalog import fixture


class PrepareReviewTest(unittest.TestCase):
    def test_preserves_unchanged_review_and_resets_changed_page(self):
        snapshot, review = fixture()
        snapshot["pages"][1]["categories"].append("Category:Changed")
        result = prepare(snapshot, review)
        self.assertTrue(result["decisions"][0]["include"])
        self.assertIsNone(result["decisions"][1]["include"])

    def test_parser_version_change_requires_fresh_review(self):
        snapshot, review = fixture()
        snapshot["extractorVersion"] += 1
        result = prepare(snapshot, review)
        self.assertTrue(all(entry["include"] is None for entry in result["decisions"]))

    def test_suggestions_do_not_approve_the_catalog(self):
        snapshot, _ = fixture()
        result = prepare(snapshot)
        self.assertTrue(result["decisions"][0]["suggestion"]["include"])
        self.assertIsNone(result["decisions"][0]["include"])
        self.assertIn("discontinuedHint", result["decisions"][1]["suggestion"]["reviewHints"])

    def test_pets_are_excluded_and_cannot_be_built(self):
        snapshot, review = fixture()
        snapshot["pages"][0]["categories"] = ["Category:Pets"]
        self.assertFalse(prepare(snapshot)["decisions"][0]["include"])
        review["decisions"][0]["categories"] = ["Category:Pets"]
        with self.assertRaisesRegex(ReviewError, "Pets"):
            build_catalog(snapshot, review)

    def test_suggestions_flag_shared_ids_and_require_f2p_evidence(self):
        snapshot, _ = fixture()
        snapshot["pages"][0]["categories"] = ["Category:Free-to-play NPCs"]
        snapshot["pages"][0]["idVariants"] = [
            {"members": "No", "version": "", "removal": "", "value": "120"}
        ]
        snapshot["pages"][1]["npcIds"] = [120]
        result = prepare(snapshot)
        first = result["decisions"][0]["suggestion"]
        self.assertIn("sharedNpcId", first["reviewHints"])
        self.assertIsNone(first["include"])
        self.assertTrue(first["freeToPlay"])
        snapshot["pages"][0]["idVariants"][0]["members"] = "Yes"
        self.assertIsNone(prepare(snapshot)["decisions"][0]["suggestion"]["freeToPlay"])
        snapshot["pages"][0]["idVariants"][0].update({"members": "No", "removal": "historical"})
        self.assertIsNone(prepare(snapshot)["decisions"][0]["suggestion"]["freeToPlay"])


if __name__ == "__main__":
    unittest.main()
