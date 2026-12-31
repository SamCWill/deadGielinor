package com.deadgielinor.visibility;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import java.util.Collections;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NpcVisibilityTest
{
	private final Catalog catalog = new Catalog(Collections.singletonList(
		new CatalogEntry(1, "Aggie", Collections.singleton(120), true)));

	private boolean show(int id, NpcVisibility.CompanionOwner owner)
	{
		return NpcVisibility.shouldShow(catalog, Collections.emptySet(), Collections.emptySet(), id, owner);
	}

	@Test
	public void hidesOnlyLockedCatalogEntities()
	{
		assertFalse(show(120, NpcVisibility.CompanionOwner.NOT_A_COMPANION));
		assertTrue(show(121, NpcVisibility.CompanionOwner.NOT_A_COMPANION));
		assertTrue(NpcVisibility.shouldShow(catalog, Collections.singleton(1L), Collections.emptySet(),
			120, NpcVisibility.CompanionOwner.NOT_A_COMPANION));
		assertTrue(NpcVisibility.shouldShow(catalog, Collections.emptySet(), Collections.singleton(120),
			120, NpcVisibility.CompanionOwner.NOT_A_COMPANION));
	}

	@Test
	public void followsCompanionOwnerVisibility()
	{
		assertTrue(show(120, NpcVisibility.CompanionOwner.LOCAL_PLAYER));
		assertTrue(show(120, NpcVisibility.CompanionOwner.VISIBLE_PLAYER));
		assertFalse(show(121, NpcVisibility.CompanionOwner.HIDDEN_PLAYER));
		assertFalse(show(121, NpcVisibility.CompanionOwner.UNKNOWN));
	}

	@Test
	public void reviewedMergeRecognizesAnExistingAliasUnlock()
	{
		CatalogEntry merged = new CatalogEntry(1, new HashSet<>(Arrays.asList(1L, 2L)), "Merged",
			new HashSet<>(Arrays.asList(120, 121)), true);
		Catalog newCatalog = new Catalog(Collections.singletonList(merged));
		assertTrue(NpcVisibility.shouldShow(newCatalog, Collections.singleton(2L), Collections.emptySet(),
			120, NpcVisibility.CompanionOwner.NOT_A_COMPANION));
	}
}
