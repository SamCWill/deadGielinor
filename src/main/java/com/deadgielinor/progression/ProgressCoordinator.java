package com.deadgielinor.progression;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class ProgressCoordinator
{
	private final ProfileStore store;
	private final Map<String, Integer> startingLevels;

	public ProgressCoordinator(ProfileStore store, Map<String, Integer> startingLevels)
	{
		this.store = Objects.requireNonNull(store, "store");
		this.startingLevels = new LinkedHashMap<>(startingLevels);
		ProgressState.empty(this.startingLevels);
	}

	public Optional<ProgressState> reconcile(long accountHash, boolean loggedIn,
		boolean mainGame, boolean tutorialComplete, Map<String, Integer> currentLevels) throws IOException
	{
		return reconcile(accountHash, loggedIn, mainGame, tutorialComplete, currentLevels,
			java.util.Collections.emptyMap());
	}

	public Optional<ProgressState> reconcile(long accountHash, boolean loggedIn,
		boolean mainGame, boolean tutorialComplete, Map<String, Integer> currentLevels,
		Map<RollSource, Integer> completions) throws IOException
	{
		if (!loggedIn || !mainGame || !tutorialComplete || accountHash == -1L
			|| currentLevels == null || !currentLevels.keySet().equals(startingLevels.keySet()))
		{
			return Optional.empty();
		}
		for (Map.Entry<String, Integer> starting : startingLevels.entrySet())
		{
			Integer current = currentLevels.get(starting.getKey());
			if (current == null || current < starting.getValue() || current > 99)
			{
				return Optional.empty();
			}
		}
		return Optional.of(store.update(accountHash, state -> state.reconcile(currentLevels, completions)));
	}
}
