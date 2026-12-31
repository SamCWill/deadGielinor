package com.deadgielinor.progression;

import com.deadgielinor.catalog.CatalogEntry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

public final class ProgressState
{
	private final Map<String, Integer> startingLevels;
	private final Map<String, Integer> highWaterLevels;
	private final List<UnlockRecord> unlockHistory;
	private final Map<RollSource, Integer> completions;
	private final long earnedRolls;

	public ProgressState(Map<String, Integer> startingLevels, Map<String, Integer> highWaterLevels,
		List<UnlockRecord> unlockHistory)
	{
		this(startingLevels, highWaterLevels, unlockHistory, Collections.emptyMap());
	}

	public ProgressState(Map<String, Integer> startingLevels, Map<String, Integer> highWaterLevels,
		List<UnlockRecord> unlockHistory, Map<RollSource, Integer> completions)
	{
		SkillRollLedger ledger = new SkillRollLedger(startingLevels, highWaterLevels);
		this.completions = RollSource.highWater(Collections.emptyMap(), completions);
		this.earnedRolls = Math.addExact(ledger.getEarnedRolls(), RollSource.rolls(this.completions));
		List<UnlockRecord> history = new ArrayList<>(Objects.requireNonNull(unlockHistory, "unlockHistory"));
		if (history.stream().anyMatch(Objects::isNull)
			|| history.stream().map(UnlockRecord::getPageId).distinct().count() != history.size()
			|| history.stream().mapToLong(UnlockRecord::getCost).sum() > earnedRolls)
		{
			throw new IllegalArgumentException("Invalid unlock history");
		}
		this.startingLevels = Collections.unmodifiableMap(new LinkedHashMap<>(startingLevels));
		this.highWaterLevels = ledger.getHighWaterLevels();
		this.unlockHistory = Collections.unmodifiableList(history);
	}

	public static ProgressState empty(Map<String, Integer> startingLevels)
	{
		return new ProgressState(startingLevels, startingLevels, Collections.emptyList());
	}

	public ProgressState reconcile(Map<String, Integer> currentLevels)
	{
		return reconcile(currentLevels, Collections.emptyMap());
	}

	public ProgressState reconcile(Map<String, Integer> currentLevels, Map<RollSource, Integer> currentCompletions)
	{
		SkillRollLedger ledger = new SkillRollLedger(startingLevels, highWaterLevels);
		ledger.reconcile(currentLevels);
		return new ProgressState(startingLevels, ledger.getHighWaterLevels(), unlockHistory,
			RollSource.highWater(completions, currentCompletions));
	}

	public ProgressState unlock(CatalogEntry entry)
	{
		return unlock(entry, 1);
	}

	public ProgressState unlock(CatalogEntry entry, int cost)
	{
		Objects.requireNonNull(entry, "entry");
		if (cost != 1 && cost != 2)
		{
			throw new IllegalArgumentException("Invalid unlock cost");
		}
		if (unlockHistory.stream().anyMatch(record -> entry.getPageIds().contains(record.getPageId())))
		{
			throw new IllegalArgumentException("NPC is invalid or already unlocked");
		}
		if (getAvailableRolls() < cost)
		{
			throw new IllegalStateException("Not enough points for this resurrection");
		}
		List<UnlockRecord> history = new ArrayList<>(unlockHistory);
		history.add(new UnlockRecord(entry.getPageId(), entry.getName(), entry.getNpcIds(), cost));
		return new ProgressState(startingLevels, highWaterLevels, history, completions);
	}

	public ProgressState reset(Map<String, Integer> currentLevels)
	{
		return reset(currentLevels, Collections.emptyMap());
	}

	public ProgressState reset(Map<String, Integer> currentLevels, Map<RollSource, Integer> currentCompletions)
	{
		return empty(startingLevels).reconcile(currentLevels, currentCompletions);
	}

	public Map<RollSource, Integer> getCompletions()
	{
		return completions;
	}

	public long getEarnedRolls()
	{
		return earnedRolls;
	}

	public long getAvailableRolls()
	{
		return earnedRolls - unlockHistory.stream().mapToLong(UnlockRecord::getCost).sum();
	}

	public int nextUnlockCost(int threshold)
	{
		if (threshold < 0)
		{
			throw new IllegalArgumentException("Threshold cannot be negative");
		}
		return unlockHistory.size() < threshold ? 1 : 2;
	}

	public Map<String, Integer> getHighWaterLevels()
	{
		return highWaterLevels;
	}

	public List<UnlockRecord> getUnlockHistory()
	{
		return unlockHistory;
	}

	public Set<Integer> getRetainedUnlockedNpcIds()
	{
		return unlockHistory.stream().flatMap(record -> record.getNpcIds().stream())
			.collect(Collectors.toCollection(HashSet::new));
	}
}
