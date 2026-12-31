package com.deadgielinor.catalog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class Catalog
{
	private final List<CatalogEntry> entries;
	private final Map<Integer, CatalogEntry> entriesByNpcId;

	public Catalog(Collection<CatalogEntry> entries)
	{
		Objects.requireNonNull(entries, "entries");
		List<CatalogEntry> copy = new ArrayList<>();
		Map<Integer, CatalogEntry> byNpcId = new HashMap<>();
		Set<Long> pageIds = new HashSet<>();
		for (CatalogEntry entry : entries)
		{
			Objects.requireNonNull(entry, "entry");
			for (long pageId : entry.getPageIds())
			{
				if (!pageIds.add(pageId))
				{
					throw new IllegalArgumentException("Duplicate catalog page ID: " + pageId);
				}
			}
			for (int npcId : entry.getNpcIds())
			{
				if (byNpcId.putIfAbsent(npcId, entry) != null)
				{
					throw new IllegalArgumentException("NPC ID belongs to multiple catalog entries: " + npcId);
				}
			}
			copy.add(entry);
		}
		this.entries = Collections.unmodifiableList(copy);
		this.entriesByNpcId = Collections.unmodifiableMap(byNpcId);
	}

	public List<CatalogEntry> getEntries()
	{
		return entries;
	}

	public CatalogEntry getByNpcId(int npcId)
	{
		return entriesByNpcId.get(npcId);
	}
}
