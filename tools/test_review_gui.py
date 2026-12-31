import tempfile
import unittest
from pathlib import Path

from review_csv import export_csv, import_csv
from review_gui import ReviewSheet
from test_review_csv import review_fixture


class ReviewSheetTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.snapshot, self.review = review_fixture()
        self.review["decisions"][1]["include"] = None
        self.path = Path(directory.name) / "review.csv"
        with self.path.open("w", encoding="utf-8-sig", newline="") as output:
            export_csv(self.snapshot, self.review, output)

    def test_saved_decision_is_accepted_by_the_importer(self):
        sheet = ReviewSheet(self.path)
        values = sheet.values(1)
        values.update(include="yes", npcIds="999", freeToPlay="no", reviewReason="=checked")
        self.assertTrue(sheet.apply(1, values))
        sheet.save()
        self.assertEqual("=checked", ReviewSheet(self.path).values(1)["reviewReason"])
        with self.path.open(encoding="utf-8-sig", newline="") as source:
            result = import_csv(self.snapshot, self.review, source)
        self.assertEqual([999], result["decisions"][1]["npcIds"])
        self.assertEqual("=checked", result["decisions"][1]["reviewReason"])

    def test_invalid_decision_leaves_the_row_unchanged(self):
        sheet = ReviewSheet(self.path)
        before = dict(sheet.rows[1])
        values = sheet.values(1)
        values.update(include="yes", npcIds="123", freeToPlay="no", reviewReason="Checked")
        with self.assertRaises(ValueError):
            sheet.apply(1, values)
        self.assertEqual(before, sheet.rows[1])
        self.assertFalse(sheet.dirty)

    def test_bulk_apply_fills_included_pages_and_respects_overwrite(self):
        sheet = ReviewSheet(self.path)
        sheet.rows[1].update(suggestedIds="999", suggestedFreeToPlay="")
        decided = dict(sheet.rows[0])
        target = "no" if decided["include"] == "yes" else "yes"
        self.assertEqual((1, []), sheet.bulk_apply([0, 1], target == "yes", "Bulk", overwrite=False))
        self.assertEqual(decided, sheet.rows[0])
        sheet.bulk_apply([1], True, "Bulk", overwrite=True)
        self.assertEqual(("yes", "999", "no"), tuple(sheet.rows[1][k] for k in ("include", "npcIds", "freeToPlay")))
        sheet.bulk_apply([0, 1], False, "Gone", overwrite=True)
        self.assertEqual(["no", "no"], [row["include"] for row in sheet.rows[:2]])
        self.assertEqual("", sheet.rows[1]["npcIds"])

    def test_bulk_include_skips_pages_without_ids(self):
        sheet = ReviewSheet(self.path)
        sheet.rows[1]["suggestedIds"] = ""
        changed, skipped = sheet.bulk_apply([1], True, "Bulk", overwrite=False)
        self.assertEqual((0, 1), (changed, len(skipped)))
        self.assertEqual("", sheet.rows[1]["include"])

    def test_category_filter_matches_the_exact_category(self):
        sheet = ReviewSheet(self.path)
        sheet.categories[0] = frozenset({"Category:Pets"})
        sheet.categories[1] = frozenset({"Category:Pets of note"})
        self.assertEqual([True, False], [sheet.matches(i, "All", "Any hint", "", "Category:Pets") for i in (0, 1)])

    def test_refuses_to_overwrite_a_file_changed_elsewhere(self):
        sheet = ReviewSheet(self.path)
        with self.path.open("a", encoding="utf-8") as output:
            output.write("\n")
        changed = self.path.read_bytes()
        with self.assertRaises(ValueError):
            sheet.save()
        self.assertEqual(changed, self.path.read_bytes())


if __name__ == "__main__":
    unittest.main()
