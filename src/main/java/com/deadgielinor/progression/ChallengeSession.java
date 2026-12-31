package com.deadgielinor.progression;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

/**
 * Coordinates a single active account; an absent snapshot means the challenge is paused.
 */
public final class ChallengeSession
{
	private final ProfileStore store;
	private final ProgressCoordinator coordinator;
	private final RollService rolls;
	private volatile Snapshot snapshot;

	public ChallengeSession(ProfileStore store, Map<String, Integer> startingLevels, Catalog catalog, Random random)
	{
		this.store = Objects.requireNonNull(store, "store");
		this.coordinator = new ProgressCoordinator(store, startingLevels);
		this.rolls = new RollService(store, catalog, random);
	}

	public synchronized void refresh(long accountHash, boolean loggedIn, boolean mainGame,
		boolean tutorialComplete, Map<String, Integer> levels) throws IOException
	{
		refresh(accountHash, loggedIn, mainGame, tutorialComplete, levels, Collections.emptyMap());
	}

	public synchronized void refresh(long accountHash, boolean loggedIn, boolean mainGame,
		boolean tutorialComplete, Map<String, Integer> levels, Map<RollSource, Integer> completions)
		throws IOException
	{
		snapshot = null;
		Optional<ProgressState> state = coordinator.reconcile(accountHash, loggedIn, mainGame,
			tutorialComplete, levels, completions);
		if (state.isPresent())
		{
			snapshot = new Snapshot(accountHash, levels, completions, state.get());
		}
	}

	public Optional<Snapshot> getSnapshot()
	{
		return Optional.ofNullable(snapshot);
	}

	public synchronized void pause()
	{
		snapshot = null;
	}

	public synchronized CatalogEntry roll(boolean freeToPlayOnly, int threshold) throws IOException
	{
		Snapshot current = requireActive();
		try
		{
			CatalogEntry winner = rolls.roll(current.accountHash, freeToPlayOnly, threshold);
			snapshot = new Snapshot(current.accountHash, current.levels, current.completions,
				store.load(current.accountHash));
			return winner;
		}
		catch (IOException ex)
		{
			snapshot = null;
			throw ex;
		}
	}

	public synchronized void reset() throws IOException
	{
		Snapshot current = requireActive();
		snapshot = null;
		ProgressState state = store.update(current.accountHash,
			existing -> existing.reset(current.levels, current.completions));
		snapshot = new Snapshot(current.accountHash, current.levels, current.completions, state);
	}

	private Snapshot requireActive()
	{
		Snapshot current = snapshot;
		if (current == null)
		{
			throw new IllegalStateException("The challenge is not active");
		}
		return current;
	}

	public static final class Snapshot
	{
		private final long accountHash;
		private final Map<String, Integer> levels;
		private final Map<RollSource, Integer> completions;
		private final ProgressState state;
		private final Set<Long> unlockedPages;
		private final Set<Integer> retainedNpcIds;

		private Snapshot(long accountHash, Map<String, Integer> levels, Map<RollSource, Integer> completions,
			ProgressState state)
		{
			this.accountHash = accountHash;
			this.levels = Collections.unmodifiableMap(new LinkedHashMap<>(levels));
			this.completions = Collections.unmodifiableMap(new LinkedHashMap<>(completions));
			this.state = state;
			Set<Long> pages = new LinkedHashSet<>();
			state.getUnlockHistory().forEach(record -> pages.add(record.getPageId()));
			this.unlockedPages = Collections.unmodifiableSet(pages);
			this.retainedNpcIds = Collections.unmodifiableSet(state.getRetainedUnlockedNpcIds());
		}

		public long getAccountHash()
		{
			return accountHash;
		}

		public ProgressState getState()
		{
			return state;
		}

		public Set<Long> getUnlockedPages()
		{
			return unlockedPages;
		}

		public Set<Integer> getRetainedNpcIds()
		{
			return retainedNpcIds;
		}
	}
}
