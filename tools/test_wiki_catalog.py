import email.utils
import io
import unittest
import urllib.error
from unittest.mock import patch

from wiki_catalog import CATEGORIES, EXTRACTOR_VERSION, WikiClient, WikiError, discover, extract_ids


class WikiClientTest(unittest.TestCase):
    def test_long_retry_after_stops_instead_of_retrying_early(self):
        error = urllib.error.HTTPError("https://example.invalid", 429, "rate limited",
                                       {"Retry-After": "120"}, None)
        with patch("wiki_catalog.urllib.request.urlopen", side_effect=error) as request, \
                patch("wiki_catalog.time.sleep") as sleep:
            with self.assertRaises(WikiError):
                WikiClient(min_interval=0).query({"action": "query"})
        self.assertEqual(1, request.call_count)
        sleep.assert_not_called()

    def test_honors_http_date_retry_after(self):
        retry_date = email.utils.formatdate(10003, usegmt=True)
        error = urllib.error.HTTPError("https://example.invalid", 429, "rate limited",
                                       {"Retry-After": retry_date}, None)
        with patch("wiki_catalog.urllib.request.urlopen",
                   side_effect=[error, io.BytesIO(b'{"query": {}}')]) as request, \
                patch("wiki_catalog.time.time", return_value=10000), \
                patch("wiki_catalog.time.sleep") as sleep:
            self.assertEqual({"query": {}}, WikiClient(min_interval=0).query({"action": "query"}))
        self.assertEqual(2, request.call_count)
        sleep.assert_called_once_with(3)


class ExtractIdsTest(unittest.TestCase):
    def test_extracts_numbered_and_multiple_ids(self):
        source = "{{Infobox NPC|version1=Talk-to|id1=120|id2=121, 122}}"
        ids, uncertain, count, variants = extract_ids(source)
        self.assertEqual(([120, 121, 122], [], 1), (ids, uncertain, count))
        self.assertEqual("Talk-to", variants[0]["version"])

    def test_flags_historical_and_complex_id_values_for_review(self):
        source = "{{Infobox NPC|id=hist15550|id2={{Some template|123}}}}"
        ids, uncertain, count, _ = extract_ids(source)
        self.assertEqual([], ids)
        self.assertEqual(["id2"], [item["field"] for item in uncertain])
        self.assertEqual(1, count)

    def test_extracts_current_ids_beside_historical_ids_and_comments(self):
        source = "{{Infobox NPC|id1=11947,hist3272|id2=110<!--unused 116-->}}"
        ids, uncertain, _, _ = extract_ids(source)
        self.assertEqual([110, 11947], ids)
        self.assertEqual([], uncertain)

    def test_deduplicates_across_infoboxes_and_ignores_non_npc_templates(self):
        source = "{{Infobox NPC|id=12}}{{Infobox Monster|id=12, 13}}{{Other|id=14}}"
        ids, uncertain, count, _ = extract_ids(source)
        self.assertEqual(([12, 13], [], 2), (ids, uncertain, count))

    def test_records_mode_and_removal_context_per_id(self):
        source = ("{{Infobox NPC|version1=Normal|version2=Deadman|id1=8391|id2=8390"
                  "|removal2=some date|members=No}}")
        _, _, _, variants = extract_ids(source)
        self.assertEqual("Normal", variants[0]["version"])
        self.assertEqual("Deadman", variants[1]["version"])
        self.assertEqual("some date", variants[1]["removal"])
        self.assertEqual("No", variants[1]["members"])

    def test_discovers_overlapping_categories_and_category_continuation(self):
        class FakeClient:
            def query(self, params):
                if params.get("list") == "categorymembers":
                    if params["cmtitle"] == "Category:Monsters":
                        return {"query": {"categorymembers": [{"pageid": 1}]}}
                    return {"query": {"categorymembers": [{"pageid": 1}, {"pageid": 2}]}}
                if "clcontinue" not in params:
                    return {
                        "continue": {"continue": "||", "clcontinue": "next"},
                        "query": {"pages": [
                            {"pageid": 1, "title": "Aggie", "categories": [{"title": "Category:A"}],
                             "revisions": [{"revid": 3, "size": 20, "slots": {
                                 "main": {"content": "{{Infobox NPC|id1=120|id2=121}}"}}}]},
                            {"pageid": 2, "title": "Nigel", "revisions": [
                                {"revid": 4, "size": 30, "slots": {
                                    "main": {"content": "{{Infobox NPC|id1=8391|id2=8390}}"}}}]},
                        ]},
                    }
                return {"query": {"pages": [
                    {"pageid": 1, "title": "Aggie", "categories": [{"title": "Category:B"}]},
                    {"pageid": 2, "title": "Nigel"},
                ]}}

        pages = discover(FakeClient())["pages"]
        self.assertEqual(2, len(pages))
        self.assertEqual(["Category:A", "Category:B"], pages[0]["categories"])
        self.assertEqual([120, 121], pages[0]["npcIds"])
        self.assertEqual([8390, 8391], pages[1]["npcIds"])
        self.assertEqual("pending", pages[1]["reviewStatus"])

    def test_missing_revision_refuses_partial_snapshot(self):
        class FakeClient:
            def query(self, params):
                if params.get("list") == "categorymembers":
                    return {"query": {"categorymembers": [{"pageid": 1}]}}
                return {"query": {"pages": [{"pageid": 1, "title": "Missing"}]}}

        with self.assertRaises(WikiError):
            discover(FakeClient())

    def test_unchanged_revision_reuses_parser_result_but_refreshes_categories(self):
        class FakeClient:
            def query(self, params):
                if params.get("list") == "categorymembers":
                    return {"query": {"categorymembers": [{"pageid": 1}]}}
                self.assert_metadata(params)
                return {"query": {"pages": [
                    {"pageid": 1, "title": "Aggie", "categories": [{"title": "Category:New"}],
                     "revisions": [{"revid": 3, "size": 20}]},
                ]}}

            @staticmethod
            def assert_metadata(params):
                if params["rvprop"] != "ids|size":
                    raise AssertionError("Unexpected content download")

        previous = {
            "schemaVersion": 1, "extractorVersion": EXTRACTOR_VERSION,
            "sourceCategories": list(CATEGORIES), "pages": [{
                "pageId": 1, "revisionId": 3, "npcIds": [120, 121],
                "unparsedIdFields": [], "infoboxCount": 1, "idVariants": [{"field": "id1"}],
            }],
        }
        page = discover(FakeClient(), previous)["pages"][0]
        self.assertEqual([120, 121], page["npcIds"])
        self.assertEqual(["Category:New"], page["categories"])

    def test_revision_change_fetches_content_and_refuses_a_second_change(self):
        class FakeClient:
            def query(self, params):
                if params.get("list") == "categorymembers":
                    return {"query": {"categorymembers": [{"pageid": 1}]}}
                if params["rvprop"] == "ids|size":
                    return {"query": {"pages": [
                        {"pageid": 1, "title": "Aggie", "revisions": [{"revid": 4, "size": 20}]},
                    ]}}
                return {"query": {"pages": [
                    {"pageid": 1, "title": "Aggie", "revisions": [
                        {"revid": 5, "size": 30, "slots": {
                            "main": {"content": "{{Infobox NPC|id=120}}"}}}]},
                ]}}

        previous = {
            "schemaVersion": 1, "extractorVersion": EXTRACTOR_VERSION,
            "sourceCategories": list(CATEGORIES), "pages": [{
                "pageId": 1, "revisionId": 3, "npcIds": [120],
                "unparsedIdFields": [], "infoboxCount": 1, "idVariants": [],
            }],
        }
        with self.assertRaises(WikiError):
            discover(FakeClient(), previous)


if __name__ == "__main__":
    unittest.main()
