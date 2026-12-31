package com.deadgielinor.progression;

import java.util.LinkedHashMap;
import java.util.Map;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ProgressCoordinatorTest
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

	private Filepath root()
	{
		return Filepath.Unchecked.getRooted(temp.getRoot().toPath());
	}

	@Test
	public void waitsForReliableMainGameAccountData() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		ProgressCoordinator coordinator = new ProgressCoordinator(store, levels(10, 1));
		assertFalse(coordinator.reconcile(-1, true, true, true, levels(11, 3)).isPresent());
		assertFalse(coordinator.reconcile(1, true, false, true, levels(11, 3)).isPresent());
		assertFalse(coordinator.reconcile(1, true, true, false, levels(11, 3)).isPresent());
		assertFalse(coordinator.reconcile(1, true, true, true, levels(1, 3)).isPresent());
		assertEquals(0, store.load(1).getEarnedRolls());
		assertEquals(3, coordinator.reconcile(1, true, true, true, levels(11, 3))
			.get().getEarnedRolls());
		assertEquals(3, coordinator.reconcile(1, true, true, true, levels(11, 3))
			.get().getEarnedRolls());
	}

	@Test
	public void reconcilesAccountsSeparately() throws Exception
	{
		ProfileStore store = new ProfileStore(root(), levels(10, 1));
		ProgressCoordinator coordinator = new ProgressCoordinator(store, levels(10, 1));
		assertEquals(3, coordinator.reconcile(1, true, true, true, levels(11, 3)).get().getEarnedRolls());
		assertEquals(1, coordinator.reconcile(2, true, true, true, levels(10, 2)).get().getEarnedRolls());
		assertEquals(3, store.load(1).getEarnedRolls());
	}
}
