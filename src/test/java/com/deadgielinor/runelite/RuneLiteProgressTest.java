package com.deadgielinor.runelite;

import com.deadgielinor.progression.ProgressState;
import com.deadgielinor.progression.RollSource;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.WorldType;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RuneLiteProgressTest
{
	@Test
	public void currentApiSkillsHaveExpectedMaximumBudget()
	{
		Map<String, Integer> starting = RuneLiteProgress.startingLevels();
		Map<String, Integer> maxed = new LinkedHashMap<>();
		starting.forEach((skill, level) -> maxed.put(skill, 99));
		assertEquals(24, starting.size());
		assertEquals(2343, ProgressState.empty(starting).reconcile(maxed).getEarnedRolls());
	}

	@Test
	public void completionCountsAreSummedAcrossDiaryRegions()
	{
		Client client = mock(Client.class);
		when(client.getVarpValue(VarPlayerID.QP)).thenReturn(7);
		when(client.getVarbitValue(VarbitID.ARDOUGNE_MED_COUNT)).thenReturn(2);
		when(client.getVarbitValue(VarbitID.KARAMJA_MED_COUNT)).thenReturn(3);
		when(client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_HARD)).thenReturn(4);
		Map<RollSource, Integer> counts = RuneLiteProgress.currentCompletions(client);
		assertEquals(7, counts.get(RollSource.QUEST_POINT).intValue());
		assertEquals(5, counts.get(RollSource.DIARY_MEDIUM).intValue());
		assertEquals(4, counts.get(RollSource.COMBAT_HARD).intValue());
		assertEquals(7 + 5 * 2 + 4 * 3, RollSource.rolls(counts));
	}

	@Test
	public void mainWorldsAreSeparateFromAlternateProgression()
	{
		assertTrue(RuneLiteProgress.isMainGame(EnumSet.of(WorldType.MEMBERS, WorldType.PVP)));
		assertFalse(RuneLiteProgress.isMainGame(EnumSet.of(WorldType.DEADMAN)));
		assertFalse(RuneLiteProgress.isMainGame(EnumSet.of(WorldType.SEASONAL)));
		assertFalse(RuneLiteProgress.isMainGame(null));
	}
}
