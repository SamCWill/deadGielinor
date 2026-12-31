package com.deadgielinor.progression;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public final class UnlockRecord
{
	private final long pageId;
	private final String name;
	private final Set<Integer> npcIds;
	private final int cost;

	public UnlockRecord(long pageId, String name, Set<Integer> npcIds)
	{
		this(pageId, name, npcIds, 1);
	}

	public UnlockRecord(long pageId, String name, Set<Integer> npcIds, int cost)
	{
		if (pageId <= 0 || name == null || name.trim().isEmpty() || (cost != 1 && cost != 2))
		{
			throw new IllegalArgumentException("Invalid unlock record");
		}
		Set<Integer> ids = new LinkedHashSet<>(Objects.requireNonNull(npcIds, "npcIds"));
		if (ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id < 0))
		{
			throw new IllegalArgumentException("Invalid unlock NPC IDs");
		}
		this.pageId = pageId;
		this.name = name;
		this.npcIds = Collections.unmodifiableSet(ids);
		this.cost = cost;
	}

	public int getCost()
	{
		return cost;
	}

	public long getPageId()
	{
		return pageId;
	}

	public String getName()
	{
		return name;
	}

	public Set<Integer> getNpcIds()
	{
		return npcIds;
	}
}
