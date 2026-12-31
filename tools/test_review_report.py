import unittest

from review_report import report


class ReviewReportTest(unittest.TestCase):
    def test_event_category_is_a_hint_and_shared_ids_are_reported(self):
        snapshot = {"schemaVersion": 1, "extractorVersion": 2, "pages": [
            {"pageId": 1, "title": "Aggie", "npcIds": [120], "infoboxCount": 1, "unparsedIdFields": [],
             "categories": ["Category:2025 Christmas event"],
             "idVariants": [{"removal": "", "version": "Normal", "value": "120"}]},
            {"pageId": 2, "title": "Other", "npcIds": [120], "infoboxCount": 1, "unparsedIdFields": [],
             "categories": [],
             "idVariants": [{"removal": "", "version": "", "value": "120"}]},
        ]}
        result = report(snapshot)
        self.assertEqual(2, result["pagesWithNumericNpcIds"])
        self.assertEqual([1], result["flaggedPageIds"]["eventOrModeCategoryHint"])
        self.assertEqual([{"npcId": 120, "pageIds": [1, 2]}], result["sharedNpcIds"])

    def test_leagues_and_speedrunning_variants_are_review_hints(self):
        snapshot = {"schemaVersion": 1, "extractorVersion": 2, "pages": [
            {"pageId": 1, "title": "Example", "npcIds": [120], "infoboxCount": 1,
             "unparsedIdFields": [], "categories": [],
             "idVariants": [{"removal": "", "version": "Leagues V", "value": "120"}]},
            {"pageId": 2, "title": "Other", "npcIds": [121], "infoboxCount": 1,
             "unparsedIdFields": [], "categories": [],
             "idVariants": [{"removal": "", "version": "Quest Speedrunning", "value": "121"}]},
        ]}
        self.assertEqual([1, 2], report(snapshot)["flaggedPageIds"]["specialOrHistoricalVariantHint"])


if __name__ == "__main__":
    unittest.main()
