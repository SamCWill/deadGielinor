package com.deadgielinor.visibility;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import java.util.Objects;
import java.util.Set;

public final class NpcVisibility
{
	public enum CompanionOwner
	{
		NOT_A_COMPANION,
		LOCAL_PLAYER,
		VISIBLE_PLAYER,
		HIDDEN_PLAYER,
		UNKNOWN
	}

	private NpcVisibility()
	{
	}

	public static boolean shouldShow(Catalog catalog, Set<Long> unlockedPages,
		Set<Integer> retainedUnlockedNpcIds, int effectiveNpcId, CompanionOwner owner)
	{
		Objects.requireNonNull(catalog, "catalog");
		Objects.requireNonNull(unlockedPages, "unlockedPages");
		Objects.requireNonNull(retainedUnlockedNpcIds, "retainedUnlockedNpcIds");
		Objects.requireNonNull(owner, "owner");
		switch (owner)
		{
			case LOCAL_PLAYER:
			case VISIBLE_PLAYER:
				return true;
			case HIDDEN_PLAYER:
			case UNKNOWN:
				return false;
			case NOT_A_COMPANION:
				CatalogEntry entry = catalog.getByNpcId(effectiveNpcId);
				if (entry == null || retainedUnlockedNpcIds.contains(effectiveNpcId))
				{
					return true;
				}
				for (long pageId : entry.getPageIds())
				{
					if (unlockedPages.contains(pageId))
					{
						return true;
					}
				}
				return false;
			default:
				throw new IllegalArgumentException("Unrecognized companion owner");
		}
	}
}
