import unittest

from build_catalog import ReviewError, build_catalog, historical_aliases
from catalog_sources import SOURCE_CATEGORIES


def fixture():
    return (
        {"schemaVersion": 1, "extractorVersion": 2, "sourceCategories": list(SOURCE_CATEGORIES), "pages": [
            {"pageId": 1, "title": "Aggie", "revisionId": 101,
             "npcIds": [120, 121], "idVariants": [], "categories": ["Category:Non-player characters"],
             "infoboxCount": 1, "unparsedIdFields": []},
            {"pageId": 2, "title": "Event Aggie", "revisionId": 102,
             "npcIds": [999], "idVariants": [], "categories": ["Category:Discontinued content"],
             "infoboxCount": 1, "unparsedIdFields": []},
        ]},
        {"schemaVersion": 1, "extractorVersion": 2, "decisions": [
            {"pageId": 1, "title": "Aggie", "revisionId": 101, "categories": ["Category:Non-player characters"],
             "include": True, "npcIds": [120, 121], "freeToPlay": True, "reviewReason": "Permanent NPC"},
            {"pageId": 2, "title": "Event Aggie", "revisionId": 102, "categories": ["Category:Discontinued content"],
             "include": False, "reviewReason": "Discontinued event"},
        ]},
    )


class BuildCatalogTest(unittest.TestCase):
    def test_leaves_out_objects_but_keeps_scenery_characters(self):
        def add(page_id, title, category):
            page = {**snapshot["pages"][0], "pageId": page_id, "title": title, "npcIds": [page_id],
                    "categories": [category]}
            snapshot["pages"].append(page)
            review["decisions"].append({**review["decisions"][0], "pageId": page_id, "title": title,
                                        "categories": [category], "npcIds": [page_id]})

        snapshot, review = fixture()
        add(3, "Weak Barrier", "Category:Non-interactive scenery")
        add(4, "Coal (Blast Furnace)", "Category:Non-player characters")
        add(5, "Juna", "Category:Members' scenery")
        entries = build_catalog(snapshot, review)["entries"]
        self.assertEqual(["Aggie", "Juna"], [entry["name"] for entry in entries])

    def test_boss_body_part_is_unlocked_with_its_boss(self):
        snapshot, review = fixture()
        for page_id, title in ((3, "Core"), (4, "Tumeken's Warden")):
            category = "Category:Monsters"
            snapshot["pages"].append({**snapshot["pages"][0], "pageId": page_id, "title": title,
                                      "npcIds": [page_id], "categories": [category]})
            review["decisions"].append({**review["decisions"][0], "pageId": page_id, "title": title,
                                        "categories": [category], "npcIds": [page_id]})
        entries = build_catalog(snapshot, review)["entries"]
        self.assertEqual(["Aggie", "Tumeken's Warden"], [entry["name"] for entry in entries])
        self.assertEqual([3, 4], entries[1]["npcIds"])
        self.assertEqual(4, entries[1]["pageId"])

    def test_arena_copy_is_unlocked_with_the_original(self):
        snapshot, review = fixture()
        for page_id, title in ((3, "Count Draynor (Nightmare Zone)"), (4, "Count Draynor"),
                               (5, "Elvarg (PvM Arena)")):
            category = "Category:Monsters"
            snapshot["pages"].append({**snapshot["pages"][0], "pageId": page_id, "title": title,
                                      "npcIds": [page_id], "categories": [category]})
            review["decisions"].append({**review["decisions"][0], "pageId": page_id, "title": title,
                                        "categories": [category], "npcIds": [page_id]})
        entries = build_catalog(snapshot, review)["entries"]
        self.assertEqual(["Aggie", "Count Draynor", "Elvarg (PvM Arena)"], [entry["name"] for entry in entries])
        self.assertEqual([3, 4], entries[1]["npcIds"])

    def test_grouped_pages_become_one_unlock_listing_each_individual(self):
        def add(page_id, title):
            category = "Category:Monsters"
            snapshot["pages"].append({**snapshot["pages"][0], "pageId": page_id, "title": title,
                                      "npcIds": [page_id], "categories": [category]})
            review["decisions"].append({**review["decisions"][0], "pageId": page_id, "title": title,
                                        "categories": [category], "npcIds": [page_id], "freeToPlay": False})

        snapshot, review = fixture()
        add(3, "Boris")
        add(4, "Alexis")
        add(5, "Georgy")
        grouping = {"schemaVersion": 1, "groups": [{"name": "Werewolves", "pages": [
            {"pageId": page_id, "title": title}
            for page_id, title in ((3, "Boris"), (4, "Alexis"), (5, "Georgy"))]}]}
        entries = build_catalog(snapshot, review, build_catalog(snapshot, review), grouping)["entries"]
        self.assertEqual(["Aggie", "Werewolves"], [entry["name"] for entry in entries])
        group = entries[1]
        self.assertEqual([3, 4, 5], group["npcIds"])
        self.assertEqual(["Alexis", "Boris", "Georgy"], [member["name"] for member in group["members"]])
        self.assertNotIn("members", entries[0])

        for broken in ([{"pageId": 3, "title": "Boris"}],
                       [{"pageId": 3, "title": "Boris"}, {"pageId": 2, "title": "Event Aggie"}],
                       [{"pageId": 3, "title": "Boris"}, {"pageId": 3, "title": "Boris"}]):
            grouping["groups"][0]["pages"] = broken
            with self.assertRaises(ReviewError):
                build_catalog(snapshot, review, grouping=grouping)

    def test_builds_only_reviewed_entries(self):
        snapshot, review = fixture()
        entries = build_catalog(snapshot, review)["entries"]
        self.assertEqual(1, len(entries))
        self.assertEqual([120, 121], entries[0]["npcIds"])
        self.assertTrue(entries[0]["freeToPlay"])

    def test_refuses_missing_or_stale_reviews(self):
        snapshot, review = fixture()
        review["decisions"].pop()
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)

    def test_inclusions_and_exclusions_require_review_reasons(self):
        for index in (0, 1):
            for reason in (None, "", "   ", 1):
                snapshot, review = fixture()
                review["decisions"][index]["reviewReason"] = reason
                with self.assertRaises(ReviewError):
                    build_catalog(snapshot, review)

    def test_requires_the_complete_discovery_sources(self):
        snapshot, review = fixture()
        snapshot["sourceCategories"] = ["Category:Monsters"]
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)
        snapshot, review = fixture()
        snapshot["pages"] = []
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)

    def test_category_changes_invalidate_review(self):
        snapshot, review = fixture()
        snapshot["pages"][0]["categories"].append("Category:Changed")
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)
        snapshot, review = fixture()
        review["decisions"][0]["revisionId"] = 100
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)

    def test_refuses_shared_id_unless_reviewed_as_a_merge(self):
        snapshot, review = fixture()
        snapshot["pages"][1]["npcIds"] = [120, 999]
        review["decisions"][1].update(include=True, npcIds=[120, 999], freeToPlay=False)
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)
        review["decisions"][1]["mergeInto"] = 1
        entries = build_catalog(snapshot, review)["entries"]
        self.assertEqual([120, 121, 999], entries[0]["npcIds"])
        self.assertEqual(2, len(entries[0]["wikiPages"]))

    def test_unextracted_ids_need_documented_override(self):
        snapshot, review = fixture()
        review["decisions"][0]["npcIds"] = [123]
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)
        review["decisions"][0]["overrideReason"] = "Wiki infobox uses a template"
        self.assertEqual([123], build_catalog(snapshot, review)["entries"][0]["npcIds"])

    def test_rejects_ids_that_java_cannot_represent(self):
        snapshot, review = fixture()
        review["decisions"][0]["npcIds"] = [2_147_483_648]
        review["decisions"][0]["overrideReason"] = "Out of range"
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)
        snapshot, review = fixture()
        previous = build_catalog(snapshot, review)
        previous["idHistory"][0]["npcId"] = 2_147_483_648
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review, previous)

    def test_rejects_metadata_that_cannot_load_in_java(self):
        snapshot, review = fixture()
        snapshot["pages"][0]["title"] = " "
        review["decisions"][0]["title"] = " "
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)
        snapshot, review = fixture()
        snapshot["pages"][0]["pageId"] = True
        review["decisions"][0]["pageId"] = True
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review)

    def test_reassigned_id_requires_explicit_state_migration(self):
        snapshot, review = fixture()
        previous = build_catalog(snapshot, review)
        snapshot["pages"][1]["npcIds"] = [120]
        review["decisions"][0]["npcIds"] = [121]
        review["decisions"][1].update(include=True, npcIds=[120], freeToPlay=True)
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review, previous)

    def test_removed_id_stays_reserved_across_future_catalogs(self):
        snapshot, review = fixture()
        first = build_catalog(snapshot, review)
        review["decisions"][0]["npcIds"] = [121]
        second = build_catalog(snapshot, review, first)
        snapshot["pages"][1]["npcIds"] = [120]
        review["decisions"][1].update(include=True, npcIds=[120], freeToPlay=True)
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review, second)

    def test_removed_group_member_remains_an_unlock_alias(self):
        snapshot, review = fixture()
        review["decisions"][1].update(include=True, npcIds=[999], freeToPlay=True, mergeInto=1)
        previous = build_catalog(snapshot, review)
        review["decisions"][0]["include"] = False
        review["decisions"][1].pop("mergeInto")
        updated = build_catalog(snapshot, review, previous)
        self.assertEqual(2, updated["entries"][0]["pageId"])
        self.assertEqual([1, 2], [page["pageId"] for page in updated["entries"][0]["wikiPages"]])
        self.assertTrue(updated["entries"][0]["wikiPages"][0]["historical"])
        self.assertEqual([1, 2], next(item["pageIds"] for item in updated["idHistory"]
                                    if item["npcId"] == 999))

    def test_previously_merged_pages_cannot_be_split_without_migration(self):
        snapshot, review = fixture()
        review["decisions"][1].update(include=True, npcIds=[999], freeToPlay=True, mergeInto=1)
        previous = build_catalog(snapshot, review)
        review["decisions"][1].pop("mergeInto")
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review, previous)
        review["decisions"][1]["include"] = False
        intermediate = build_catalog(snapshot, review, previous)
        review["decisions"][1]["include"] = True
        with self.assertRaises(ReviewError):
            build_catalog(snapshot, review, intermediate)

    def test_aliases_survive_temporary_removal_of_the_entire_group(self):
        snapshot, review = fixture()
        review["decisions"][1].update(include=True, npcIds=[999], freeToPlay=True, mergeInto=1)
        previous = build_catalog(snapshot, review)
        third = {"pageId": 3, "title": "Third", "revisionId": 103,
                 "npcIds": [333], "idVariants": [], "categories": []}
        snapshot["pages"].append(third)
        review["decisions"].append({"pageId": 3, "title": "Third", "revisionId": 103,
                                    "categories": [], "include": True, "npcIds": [333],
                                    "freeToPlay": True, "reviewReason": "Current NPC"})
        review["decisions"][0]["include"] = False
        review["decisions"][1]["include"] = False
        intermediate = build_catalog(snapshot, review, previous)
        review["decisions"][1]["include"] = True
        review["decisions"][1].pop("mergeInto")
        restored = build_catalog(snapshot, review, intermediate)
        entry = next(entry for entry in restored["entries"] if entry["pageId"] == 2)
        self.assertEqual([1, 2], [page["pageId"] for page in entry["wikiPages"]])
        self.assertTrue(entry["wikiPages"][0]["historical"])

    def test_transitive_historical_aliases_cannot_be_split(self):
        history = {120: {1, 2}, 121: {2, 3}}
        self.assertEqual({1, 2, 3}, historical_aliases({3: [3]}, history)[3])
        with self.assertRaises(ReviewError):
            historical_aliases({1: [1], 3: [3]}, history)


if __name__ == "__main__":
    unittest.main()
