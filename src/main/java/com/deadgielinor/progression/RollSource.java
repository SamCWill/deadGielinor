package com.deadgielinor.progression;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Countable completions, other than skill levels, that earn rolls.
 */
public enum RollSource
{
	QUEST_POINT(Category.QUESTS, 1),
	DIARY_EASY(Category.DIARIES, 1),
	DIARY_MEDIUM(Category.DIARIES, 2),
	DIARY_HARD(Category.DIARIES, 3),
	DIARY_ELITE(Category.DIARIES, 4),
	COMBAT_EASY(Category.COMBAT, 1),
	COMBAT_MEDIUM(Category.COMBAT, 2),
	COMBAT_HARD(Category.COMBAT, 3),
	COMBAT_ELITE(Category.COMBAT, 4),
	COMBAT_MASTER(Category.COMBAT, 5),
	COMBAT_GRANDMASTER(Category.COMBAT, 6);

	public enum Category
	{
		QUESTS, DIARIES, COMBAT
	}

	private final Category category;
	private final int rolls;

	RollSource(Category category, int rolls)
	{
		this.category = category;
		this.rolls = rolls;
	}

	public static long rolls(Map<RollSource, Integer> counts, Category category)
	{
		return counts.entrySet().stream()
			.filter(entry -> entry.getKey().category == category)
			.mapToLong(entry -> (long) entry.getKey().rolls * entry.getValue())
			.sum();
	}

	public static long rolls(Map<RollSource, Integer> counts)
	{
		long total = 0;
		for (Category category : Category.values())
		{
			total += rolls(counts, category);
		}
		return total;
	}

	/** Keeps the highest count seen for each source, so a completion is only rewarded once. */
	static Map<RollSource, Integer> highWater(Map<RollSource, Integer> previous, Map<RollSource, Integer> current)
	{
		Map<RollSource, Integer> merged = new EnumMap<>(RollSource.class);
		for (Map<RollSource, Integer> counts : java.util.Arrays.asList(previous, current))
		{
			Objects.requireNonNull(counts, "counts").forEach((source, count) ->
			{
				if (source == null || count == null || count < 0 || count > 100_000)
				{
					throw new IllegalArgumentException("Invalid completion count");
				}
				if (count > 0)
				{
					merged.merge(source, count, Math::max);
				}
			});
		}
		return Collections.unmodifiableMap(merged);
	}
}
