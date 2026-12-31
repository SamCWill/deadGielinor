package com.deadgielinor.progression;

import com.deadgielinor.catalog.CatalogEntry;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.Map;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class ProfileStoreTest
{
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	private static Map<String, Integer> levels(int hitpoints, int woodcutting)
	{
		Map<String, Integer> levels = new LinkedHashMap<>();
		levels.put("Hitpoints", hitpoints);
		levels.put("Woodcutting", woodcutting);
		return levels;
	}

	private static CatalogEntry aggie()
	{
		return new CatalogEntry(15986, "Aggie", Collections.singleton(120), true);
	}

	private Filepath root()
	{
		return Filepath.Unchecked.getRooted(temp.getRoot().toPath());
	}

	@Test
	public void skillsAddedAfterAProfileWasSavedStartAtTheirStartingLevel() throws Exception
	{
		new ProfileStore(root(), levels(10, 1)).update(1L, state -> state.reconcile(levels(11, 1)));
		Map<String, Integer> expanded = levels(10, 1);
		expanded.put("Sailing", 1);
		ProfileStore store = new ProfileStore(root(), expanded);
		assertEquals(1, store.load(1L).getAvailableRolls());
		Map<String, Integer> current = levels(11, 1);
		current.put("Sailing", 3);
		assertEquals(3, store.update(1L, state -> state.reconcile(current)).getAvailableRolls());
	}

	@Test
	public void persistsRollsAndHistorySeparatelyPerAccount() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		store.update(1L, state -> state.reconcile(levels(11, 3)).unlock(aggie()));
		ProfileStore reopened = new ProfileStore(root(), levels(10, 1));
		assertEquals(2, reopened.load(1L).getAvailableRolls());
		assertEquals(15986, reopened.load(1L).getUnlockHistory().get(0).getPageId());
		assertEquals(Collections.singleton(120), reopened.load(1L).getRetainedUnlockedNpcIds());
		assertEquals(0, reopened.load(2L).getAvailableRolls());
		assertEquals(2, reopened.update(1L, state -> state.reconcile(levels(11, 3))).getAvailableRolls());
	}

	@Test
	public void legacyHistoryWithoutCostStillCostsOne() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		store.update(1L, state -> state.reconcile(levels(10, 3)).unlock(aggie()));
		java.nio.file.Path path = temp.getRoot().toPath().resolve("account-1.properties");
		String legacy = Files.readString(path).replaceAll("(?m)^history\\.0\\.cost=1\\R", "");
		Files.writeString(path, legacy);
		ProgressState loaded = store.load(1L);
		assertEquals(1, loaded.getUnlockHistory().get(0).getCost());
		assertEquals(1, loaded.getAvailableRolls());
	}

	@Test
	public void completionsEarnWeightedRollsOnceAndSurviveReload() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		Map<RollSource, Integer> completions = new java.util.EnumMap<>(RollSource.class);
		completions.put(RollSource.QUEST_POINT, 3);
		completions.put(RollSource.DIARY_ELITE, 2);
		completions.put(RollSource.COMBAT_MASTER, 1);
		store.update(1L, state -> state.reconcile(levels(10, 1), completions).unlock(aggie()));
		assertEquals(15, store.load(1L).getAvailableRolls());

		// Varbits that have not loaded yet read as zero.
		store.update(1L, state -> state.reconcile(levels(10, 1),
			Collections.singletonMap(RollSource.QUEST_POINT, 0)));
		ProgressState later = store.update(1L, state -> state.reconcile(levels(10, 1),
			Collections.singletonMap(RollSource.QUEST_POINT, 5)));
		assertEquals(17, later.getAvailableRolls());
		assertEquals(17, store.load(1L).getAvailableRolls());
		assertEquals(18, store.update(1L, state -> state.reset(levels(10, 1), later.getCompletions()))
			.getAvailableRolls());
	}

	@Test
	public void rejectsDuplicateUnlockWithoutChangingSavedState() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		store.update(1L, state -> state.reconcile(levels(11, 3)).unlock(aggie()));
		assertThrows(IllegalArgumentException.class, () -> store.update(1L, state -> state.unlock(aggie())));
		assertEquals(2, store.load(1L).getAvailableRolls());
	}

	@Test
	public void corruptedProfileIsReportedInsteadOfReset() throws Exception
	{
		Files.writeString(temp.getRoot().toPath().resolve("account-1.properties"), "schema=1\nhistory.count=0\n");
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		assertThrows(java.io.IOException.class, () -> store.load(1L));
	}

	@Test
	public void resetClearsHistoryAndRecreditsCurrentLevels() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		store.update(1L, state -> state.reconcile(levels(11, 3)).unlock(aggie()));
		ProgressState reset = store.update(1L, state -> state.reset(levels(11, 3)));
		assertEquals(3, reset.getAvailableRolls());
		assertEquals(0, store.load(1L).getUnlockHistory().size());
	}

	@Test
	public void cannotSpendUnavailableRollsOrUseUnknownAccount() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		assertThrows(IllegalStateException.class, () -> store.update(1L, state -> state.unlock(aggie())));
		assertThrows(IllegalArgumentException.class, () -> store.load(-1L));
		assertEquals(0, store.load(1L).getAvailableRolls());
	}

	@Test
	public void saveFailureIsReported() throws Exception
	{
		Filepath notDirectory = Filepath.Unchecked.getRooted(temp.newFile("not-a-directory").toPath());
		ProfileStore store = new ProfileStore(notDirectory, levels(10, 1));
		assertThrows(java.io.IOException.class,
			() -> store.update(1L, state -> state.reconcile(levels(11, 3)).unlock(aggie())));
	}
}
