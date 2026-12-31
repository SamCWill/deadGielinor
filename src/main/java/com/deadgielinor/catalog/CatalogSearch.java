package com.deadgielinor.catalog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public final class CatalogSearch
{
	public enum Status
	{
		ALL,
		LOCKED,
		UNLOCKED
	}

	private CatalogSearch()
	{
	}

	public static List<CatalogEntry> filter(Catalog catalog, Set<Long> unlockedPages,
		String query, Status status, boolean freeToPlayOnly)
	{
		Objects.requireNonNull(catalog, "catalog");
		Objects.requireNonNull(unlockedPages, "unlockedPages");
		Objects.requireNonNull(status, "status");
		String normalized = Objects.requireNonNull(query, "query").trim().toLowerCase(Locale.ROOT);
		List<CatalogEntry> result = new ArrayList<>();
		for (CatalogEntry entry : catalog.getEntries())
		{
			boolean unlocked = entry.getPageIds().stream().anyMatch(unlockedPages::contains);
			if ((status == Status.LOCKED && unlocked) || (status == Status.UNLOCKED && !unlocked)
				|| (freeToPlayOnly && !entry.isFreeToPlay())
				|| !matches(entry, normalized))
			{
				continue;
			}
			result.add(entry);
		}
		result.sort(Comparator.comparing(entry -> entry.getName().toLowerCase(Locale.ROOT)));
		return result;
	}

	/** True if the unlock's name, or the name of any NPC in its group, contains the lower-case query. */
	public static boolean matches(CatalogEntry entry, String query)
	{
		return contains(entry.getName(), query)
			|| entry.getMembers().stream().anyMatch(member -> contains(member.getName(), query));
	}

	public static boolean contains(String name, String query)
	{
		return name.toLowerCase(Locale.ROOT).contains(query);
	}
}
