import csv
import io
import json
import unittest

from review_csv import FIELDS, LEGACY_FIELDS, export_csv, import_csv
from test_build_catalog import fixture


def review_fixture():
    snapshot, review = fixture()
    for decision in review["decisions"]:
        decision["reviewReason"] = "Reviewed"
    return snapshot, review


def rows_from(snapshot, review):
    output = io.StringIO(newline="")
    export_csv(snapshot, review, output)
    return list(csv.DictReader(io.StringIO(output.getvalue(), newline="")))


def read_rows(snapshot, review, rows, allow_partial=False, allow_review_changes=False):
    output = io.StringIO(newline="")
    writer = csv.DictWriter(output, fieldnames=FIELDS, lineterminator="\n")
    writer.writeheader()
    writer.writerows(rows)
    return import_csv(snapshot, review, io.StringIO(output.getvalue(), newline=""),
                      allow_partial, allow_review_changes)


class ReviewCsvTest(unittest.TestCase):
    def test_round_trip_preserves_review_and_leaves_suggestions_pending(self):
        snapshot, review = review_fixture()
        review["decisions"][0]["reviewReason"] = "Permanent NPC"
        review["decisions"][1]["include"] = None
        rows = rows_from(snapshot, review)
        result = read_rows(snapshot, review, rows)
        self.assertTrue(result["decisions"][0]["include"])
        self.assertEqual([120, 121], result["decisions"][0]["npcIds"])
        self.assertIsNone(result["decisions"][1]["include"])
        self.assertNotIn("npcIds", result["decisions"][1])

    def test_new_inclusion_requires_explicit_ids_pool_and_reason(self):
        snapshot, review = review_fixture()
        review["decisions"][1]["include"] = None
        rows = rows_from(snapshot, review)
        rows[1]["include"] = "yes"
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)
        rows[1].update(npcIds="999", freeToPlay="no", reviewReason="Reviewed variant")
        result = read_rows(snapshot, review, rows)
        decision = result["decisions"][1]
        self.assertEqual([999], decision["npcIds"])
        self.assertFalse(decision["freeToPlay"])

    def test_rejects_removed_duplicate_or_stale_rows(self):
        snapshot, review = review_fixture()
        rows = rows_from(snapshot, review)
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows[:1])
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows + rows[:1])
        rows[0]["revisionId"] = "100"
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)

    def test_partial_batch_preserves_other_decisions(self):
        snapshot, review = review_fixture()
        review["decisions"][1]["include"] = None
        output = io.StringIO(newline="")
        export_csv(snapshot, review, output, pending_only=True, limit=1)
        rows = list(csv.DictReader(io.StringIO(output.getvalue(), newline="")))
        self.assertEqual(["2"], [row["pageId"] for row in rows])
        rows[0].update(include="yes", npcIds="999", freeToPlay="no", reviewReason="Reviewed variant")
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)
        result = read_rows(snapshot, review, rows, allow_partial=True)
        self.assertTrue(result["decisions"][0]["include"])
        self.assertEqual([120, 121], result["decisions"][0]["npcIds"])
        self.assertEqual([999], result["decisions"][1]["npcIds"])

    def test_partial_import_refuses_reviewed_stale_duplicate_and_empty_rows(self):
        snapshot, review = review_fixture()
        review["decisions"][1]["include"] = None
        rows = rows_from(snapshot, review)
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows[:1], allow_partial=True)
        with self.assertRaises(ValueError):
            read_rows(snapshot, None, rows[1:], allow_partial=True)
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, [], allow_partial=True)
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows[1:] * 2, allow_partial=True)
        rows[1]["revisionId"] = "100"
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows[1:], allow_partial=True)

    def test_batch_limit_requires_a_positive_pending_only_export(self):
        snapshot, review = review_fixture()
        for pending_only, limit in ((False, 1), (True, 0), (True, -1)):
            with self.assertRaises(ValueError):
                export_csv(snapshot, review, io.StringIO(), pending_only, limit)

    def test_export_identifies_other_pages_sharing_each_npc_id(self):
        snapshot, review = review_fixture()
        snapshot["pages"][1]["npcIds"] = [120, 999]
        rows = rows_from(snapshot, review)
        self.assertEqual(
            [{"npcId": 120, "otherPages": [{"pageId": 2, "title": "Event Aggie"}]}],
            json.loads(rows[0]["sharedNpcIds"]),
        )
        self.assertEqual(
            [{"npcId": 120, "otherPages": [{"pageId": 1, "title": "Aggie"}]}],
            json.loads(rows[1]["sharedNpcIds"]),
        )

    def test_import_accepts_previous_spreadsheet_columns(self):
        snapshot, review = review_fixture()
        rows = rows_from(snapshot, review)
        output = io.StringIO(newline="")
        writer = csv.DictWriter(output, fieldnames=LEGACY_FIELDS, extrasaction="ignore", lineterminator="\n")
        writer.writeheader()
        writer.writerows(rows)
        result = import_csv(snapshot, review, io.StringIO(output.getvalue(), newline=""))
        self.assertEqual([120, 121], result["decisions"][0]["npcIds"])

    def test_existing_decisions_cannot_be_silently_overwritten_by_stale_csv(self):
        snapshot, review = review_fixture()
        rows = rows_from(snapshot, review)
        rows[0].update(include="", npcIds="", freeToPlay="", reviewReason="")
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)
        result = read_rows(snapshot, review, rows, allow_review_changes=True)
        self.assertIsNone(result["decisions"][0]["include"])
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows[1:], allow_partial=True, allow_review_changes=True)

    def test_rejects_changed_categories_and_extractor(self):
        snapshot, review = review_fixture()
        rows = rows_from(snapshot, review)
        snapshot["pages"][0]["categories"].append("Category:Changed")
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)
        snapshot, review = review_fixture()
        rows = rows_from(snapshot, review)
        snapshot["extractorVersion"] += 1
        review["extractorVersion"] = snapshot["extractorVersion"]
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)

    def test_rejects_unexplained_or_out_of_range_ids(self):
        snapshot, review = review_fixture()
        rows = rows_from(snapshot, review)
        rows[0].update(npcIds="123", reviewReason="Reviewed")
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)
        rows[0].update(npcIds="2147483648", overrideReason="Override")
        with self.assertRaises(ValueError):
            read_rows(snapshot, review, rows)

    def test_spreadsheet_formula_titles_are_escaped_without_losing_identity(self):
        snapshot, review = review_fixture()
        snapshot["pages"][0]["title"] = "=example"
        review["decisions"][0]["title"] = "=example"
        review["decisions"][0]["reviewReason"] = "Reviewed"
        review["decisions"][1]["reviewReason"] = "Reviewed"
        rows = rows_from(snapshot, review)
        self.assertEqual("'=example", rows[0]["title"])
        self.assertTrue(read_rows(snapshot, review, rows)["decisions"][0]["include"])


if __name__ == "__main__":
    unittest.main()
