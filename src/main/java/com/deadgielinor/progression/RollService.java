package com.deadgielinor.progression;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

public final class RollService
{
	private final ProfileStore store;
	private final Catalog catalog;
	private final Random random;

	public RollService(ProfileStore store, Catalog catalog, Random random)
	{
		this.store = Objects.requireNonNull(store, "store");
		this.catalog = Objects.requireNonNull(catalog, "catalog");
		this.random = Objects.requireNonNull(random, "random");
	}

	public CatalogEntry roll(long accountHash, boolean freeToPlayOnly, int threshold) throws IOException
	{
		AtomicReference<CatalogEntry> winner = new AtomicReference<>();
		store.update(accountHash, state ->
		{
			int cost = state.nextUnlockCost(threshold);
			if (state.getAvailableRolls() < cost)
			{
				throw new IllegalStateException("Not enough points for this resurrection");
			}
			Set<Long> unlocked = new HashSet<>();
			state.getUnlockHistory().forEach(record -> unlocked.add(record.getPageId()));
			List<CatalogEntry> candidates = new ArrayList<>();
			for (CatalogEntry entry : catalog.getEntries())
			{
				if (entry.getPageIds().stream().noneMatch(unlocked::contains)
					&& (!freeToPlayOnly || entry.isFreeToPlay()))
				{
					candidates.add(entry);
				}
			}
			if (candidates.isEmpty())
			{
				throw new IllegalStateException("No locked NPCs are available in this pool");
			}
			CatalogEntry selected = candidates.get(random.nextInt(candidates.size()));
			ProgressState next = state.unlock(selected, cost);
			winner.set(selected);
			return next;
		});
		return winner.get();
	}
}
