package com.deadgielinor.catalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class CatalogEntry
{
	/** One individual within an unlock that covers several NPCs. */
	public static final class Member
	{
		private final long pageId;
		private final String name;

		public Member(long pageId, String name)
		{
			if (pageId <= 0 || name == null || name.trim().isEmpty())
			{
				throw new IllegalArgumentException("Invalid group member");
			}
			this.pageId = pageId;
			this.name = name;
		}

		public long getPageId()
		{
			return pageId;
		}

		public String getName()
		{
			return name;
		}
	}

	private final long pageId;
	private final Set<Long> pageIds;
	private final String name;
	private final Set<Integer> npcIds;
	private final boolean freeToPlay;
	private final List<Member> members;

	public CatalogEntry(long pageId, String name, Set<Integer> npcIds, boolean freeToPlay)
	{
		this(pageId, Collections.singleton(pageId), name, npcIds, freeToPlay);
	}

	public CatalogEntry(long pageId, Set<Long> pageIds, String name, Set<Integer> npcIds, boolean freeToPlay)
	{
		this(pageId, pageIds, name, npcIds, freeToPlay, Collections.emptyList());
	}

	public CatalogEntry(long pageId, Set<Long> pageIds, String name, Set<Integer> npcIds,
		boolean freeToPlay, List<Member> members)
	{
		if (pageId <= 0 || name == null || name.trim().isEmpty())
		{
			throw new IllegalArgumentException("Invalid catalog entry");
		}
		Set<Long> pages = new LinkedHashSet<>(Objects.requireNonNull(pageIds, "pageIds"));
		if (!pages.contains(pageId) || pages.stream().anyMatch(id -> id == null || id <= 0))
		{
			throw new IllegalArgumentException("Invalid catalog page IDs");
		}
		Set<Integer> ids = new LinkedHashSet<>(Objects.requireNonNull(npcIds, "npcIds"));
		if (ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id < 0))
		{
			throw new IllegalArgumentException("Invalid NPC IDs");
		}
		this.pageId = pageId;
		this.pageIds = Collections.unmodifiableSet(pages);
		this.name = name;
		this.npcIds = Collections.unmodifiableSet(ids);
		this.freeToPlay = freeToPlay;
		List<Member> individuals = new ArrayList<>(Objects.requireNonNull(members, "members"));
		if (individuals.stream().anyMatch(member -> !pages.contains(member.getPageId()))
			|| individuals.stream().map(Member::getPageId).distinct().count() != individuals.size())
		{
			throw new IllegalArgumentException("Invalid group members");
		}
		this.members = Collections.unmodifiableList(individuals);
	}

	/** The individuals covered by a group unlock; empty for a single NPC. */
	public List<Member> getMembers()
	{
		return members;
	}

	/** Pages whose picture can stand for this unlock, preferred first. */
	public List<Long> getPicturePageIds()
	{
		Set<Long> pictures = new LinkedHashSet<>();
		pictures.add(pageId);
		members.forEach(member -> pictures.add(member.getPageId()));
		return new ArrayList<>(pictures);
	}

	public Set<Long> getPageIds()
	{
		return pageIds;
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

	public boolean isFreeToPlay()
	{
		return freeToPlay;
	}
}
