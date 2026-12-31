package com.deadgielinor.progression;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class SkillRollLedger
{
	private final Map<String, Integer> startingLevels;
	private final Map<String, Integer> highWaterLevels;
	private long earnedRolls;

	public SkillRollLedger(Map<String, Integer> startingLevels)
	{
		this(startingLevels, startingLevels);
	}

	public SkillRollLedger(Map<String, Integer> startingLevels, Map<String, Integer> restoredLevels)
	{
		this.startingLevels = checkedLevels(startingLevels);
		if (this.startingLevels.isEmpty())
		{
			throw new IllegalArgumentException("At least one skill is required");
		}
		this.highWaterLevels = checkedLevels(restoredLevels);
		if (!this.highWaterLevels.keySet().equals(this.startingLevels.keySet()))
		{
			throw new IllegalArgumentException("Restored skills do not match starting skills");
		}
		for (Map.Entry<String, Integer> entry : this.startingLevels.entrySet())
		{
			int restored = this.highWaterLevels.get(entry.getKey());
			if (restored < entry.getValue())
			{
				throw new IllegalArgumentException("Restored level is below starting level");
			}
			earnedRolls += restored - entry.getValue();
		}
	}

	public long reconcile(Map<String, Integer> currentLevels)
	{
		Map<String, Integer> checked = checkedLevels(currentLevels);
		if (!checked.keySet().equals(startingLevels.keySet()))
		{
			throw new IllegalArgumentException("A valid level is required for every skill");
		}

		long gained = 0;
		for (Map.Entry<String, Integer> entry : checked.entrySet())
		{
			int previous = highWaterLevels.get(entry.getKey());
			if (entry.getValue() > previous)
			{
				gained += entry.getValue() - previous;
			}
		}
		long nextEarned = Math.addExact(earnedRolls, gained);
		for (Map.Entry<String, Integer> entry : checked.entrySet())
		{
			highWaterLevels.merge(entry.getKey(), entry.getValue(), Math::max);
		}
		earnedRolls = nextEarned;
		return gained;
	}

	public long getEarnedRolls()
	{
		return earnedRolls;
	}

	public Map<String, Integer> getHighWaterLevels()
	{
		return Collections.unmodifiableMap(new LinkedHashMap<>(highWaterLevels));
	}

	private static Map<String, Integer> checkedLevels(Map<String, Integer> levels)
	{
		Objects.requireNonNull(levels, "levels");
		Map<String, Integer> checked = new LinkedHashMap<>();
		for (Map.Entry<String, Integer> entry : levels.entrySet())
		{
			String name = entry.getKey();
			Integer level = entry.getValue();
			if (name == null || name.trim().isEmpty() || level == null || level < 1 || level > 99)
			{
				throw new IllegalArgumentException("Invalid skill level");
			}
			checked.put(name, level);
		}
		return checked;
	}
}
