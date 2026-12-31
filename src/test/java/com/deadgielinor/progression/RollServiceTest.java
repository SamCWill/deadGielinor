package com.deadgielinor.progression;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import com.deadgielinor.catalog.CatalogLoader;
import com.deadgielinor.visibility.NpcVisibility;
import java.io.StringReader;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.HashSet;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RollServiceTest
{
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	private static Map<String, Integer> levels(int level)
	{
		Map<String, Integer> levels = new LinkedHashMap<>();
		levels.put("Woodcutting", level);
		return levels;
	}

	private static CatalogEntry entry(long pageId, int npcId, boolean freeToPlay)
	{
		return new CatalogEntry(pageId, "NPC " + pageId,
			Collections.singleton(npcId), freeToPlay);
	}

	private Filepath root()
	{
		return Filepath.Unchecked.getRooted(temp.getRoot().toPath());
	}

	@Test
	public void persistsSelectionAndDoesNotRerollUnlockedEntries() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(1));
		store.update(1L, state -> state.reconcile(levels(4)));
		RollService rolls = new RollService(store,
			new Catalog(Arrays.asList(entry(1, 120, true), entry(2, 121, false))), new Random(1));
		assertEquals(1, rolls.roll(1L, true, 1000).getPageId());
		assertEquals(2, store.load(1L).getAvailableRolls());
		assertThrows(IllegalStateException.class, () -> rolls.roll(1L, true, 1000));
		assertEquals(2, store.load(1L).getAvailableRolls());
		assertEquals(2, rolls.roll(1L, false, 1000).getPageId());
		assertEquals(1L, store.load(1L).getUnlockHistory().get(0).getPageId());
		assertEquals(2L, store.load(1L).getUnlockHistory().get(1).getPageId());
	}

	@Test
	public void thresholdChargesAndPersistsActualCostsWithoutRepricingHistory() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(1));
		store.update(1L, state -> state.reconcile(levels(3)));
		RollService rolls = new RollService(store,
			new Catalog(Arrays.asList(entry(1, 120, true), entry(2, 121, true), entry(3, 122, true))),
			new Random(1));
		assertEquals(1, store.load(1L).nextUnlockCost(1));
		rolls.roll(1L, false, 1);
		assertEquals(2, store.load(1L).nextUnlockCost(1));
		assertThrows(IllegalStateException.class, () -> rolls.roll(1L, false, 1));
		assertEquals(1, store.load(1L).getAvailableRolls());
		store.update(1L, state -> state.reconcile(levels(4)));
		rolls.roll(1L, false, 1);
		ProgressState reopened = new ProfileStore(root(), levels(1)).load(1L);
		assertEquals(0, reopened.getAvailableRolls());
		assertEquals(1, reopened.getUnlockHistory().get(0).getCost());
		assertEquals(2, reopened.getUnlockHistory().get(1).getCost());
		assertEquals(1, reopened.nextUnlockCost(3));
		assertEquals(0, reopened.getAvailableRolls());
		store.update(1L, state -> state.reconcile(levels(5)));
		rolls.roll(1L, false, 3);
		assertEquals(0, store.load(1L).getAvailableRolls());
	}

	@Test
	public void zeroThresholdChargesTwoFromTheFirstUnlock() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(1));
		store.update(1L, state -> state.reconcile(levels(2)));
		RollService rolls = new RollService(store,
			new Catalog(Collections.singletonList(entry(1, 120, true))), new Random(1));
		assertThrows(IllegalStateException.class, () -> rolls.roll(1L, false, 0));
		store.update(1L, state -> state.reconcile(levels(3)));
		rolls.roll(1L, false, 0);
		assertEquals(0, store.load(1L).getAvailableRolls());
		assertEquals(2, store.load(1L).getUnlockHistory().get(0).getCost());
	}

	@Test
	public void rejectsSharedIdsInsteadOfSilentlyChoosingAnEntry()
	{
		assertThrows(IllegalArgumentException.class,
			() -> new Catalog(Arrays.asList(entry(1, 120, true), entry(2, 120, false))));
	}

	@Test
	public void oldAliasUnlockPreventsRerollAfterReviewedMerge() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(1));
		store.update(1L, state -> state.reconcile(levels(4)).unlock(entry(2, 121, true)));
		CatalogEntry merged = new CatalogEntry(1, new HashSet<>(Arrays.asList(1L, 2L)),
			"Merged", new HashSet<>(Arrays.asList(120, 121)), true);
		RollService rolls = new RollService(store, new Catalog(Collections.singletonList(merged)), new Random(1));
		assertThrows(IllegalStateException.class, () -> rolls.roll(1L, false, 1000));
		assertEquals(2, store.load(1L).getAvailableRolls());
	}

	@Test
	public void removedHistoricalPageStillUnlocksItsSurvivingGroup() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(1));
		store.update(1L, state -> state.reconcile(levels(4)).unlock(entry(1, 120, true)));
		String updated = "{\"schemaVersion\":1,\"entries\":[{\"pageId\":2,\"name\":\"Survivor\","
			+ "\"npcIds\":[999],\"freeToPlay\":true,"
			+ "\"wikiPages\":[{\"pageId\":1,\"historical\":true},{\"pageId\":2}]}]}";
		Catalog catalog = CatalogLoader.load(new StringReader(updated));
		RollService rolls = new RollService(store, catalog, new Random(1));
		assertThrows(IllegalStateException.class, () -> rolls.roll(1L, false, 1000));
		assertEquals(2, store.load(1L).getAvailableRolls());
		assertTrue(NpcVisibility.shouldShow(catalog, Collections.singleton(1L), Collections.emptySet(),
			999, NpcVisibility.CompanionOwner.NOT_A_COMPANION));
	}
}
