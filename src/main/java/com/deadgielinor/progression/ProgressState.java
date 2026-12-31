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
			|| history.size() > earnedRolls)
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
		Objects.requireNonNull(entry, "entry");
		if (unlockHistory.stream().anyMatch(record -> entry.getPageIds().contains(record.getPageId())))
		{
			throw new IllegalArgumentException("NPC is invalid or already unlocked");
		}
		if (getAvailableRolls() == 0)
		{
			throw new IllegalStateException("No rolls are available");
		}
		List<UnlockRecord> history = new ArrayList<>(unlockHistory);
		history.add(new UnlockRecord(entry.getPageId(), entry.getName(), entry.getNpcIds()));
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
		return earnedRolls - unlockHistory.size();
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
