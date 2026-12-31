package com.deadgielinor.progression;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SkillRollLedgerTest
{
	private static Map<String, Integer> levels(int hitpoints, int woodcutting)
	{
		Map<String, Integer> levels = new LinkedHashMap<>();
		levels.put("Hitpoints", hitpoints);
		levels.put("Woodcutting", woodcutting);
		return levels;
	}

	@Test
	public void creditsExistingAndOfflineLevelsOnce()
	{
		SkillRollLedger ledger = new SkillRollLedger(levels(10, 1));
		assertEquals(3, ledger.reconcile(levels(11, 3)));
		assertEquals(0, ledger.reconcile(levels(11, 3)));
		assertEquals(2, ledger.reconcile(levels(11, 5)));
		assertEquals(5, ledger.getEarnedRolls());
	}

	@Test
	public void lowerValuesDoNotReawardLevels()
	{
		SkillRollLedger ledger = new SkillRollLedger(levels(10, 1));
		ledger.reconcile(levels(11, 3));
		assertEquals(0, ledger.reconcile(levels(10, 1)));
		assertEquals(0, ledger.reconcile(levels(11, 3)));
	}

	@Test
	public void invalidOrIncompleteSnapshotDoesNotPartiallyUpdate()
	{
		SkillRollLedger ledger = new SkillRollLedger(levels(10, 1));
		Map<String, Integer> incomplete = new LinkedHashMap<>();
		incomplete.put("Hitpoints", 11);
		assertThrows(IllegalArgumentException.class, () -> ledger.reconcile(incomplete));
		assertThrows(IllegalArgumentException.class, () -> ledger.reconcile(levels(11, 0)));
		assertEquals(0, ledger.getEarnedRolls());
		assertEquals(3, ledger.reconcile(levels(11, 3)));
	}

	@Test
	public void maxedTwentyFourSkillsEarn2343Rolls()
	{
		Map<String, Integer> starting = new LinkedHashMap<>();
		Map<String, Integer> maxed = new LinkedHashMap<>();
		starting.put("Hitpoints", 10);
		maxed.put("Hitpoints", 99);
		for (int i = 0; i < 23; i++)
		{
			starting.put("Skill" + i, 1);
			maxed.put("Skill" + i, 99);
		}
		assertEquals(2343, new SkillRollLedger(starting).reconcile(maxed));
	}
}
