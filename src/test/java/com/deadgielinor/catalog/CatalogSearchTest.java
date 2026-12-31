package com.deadgielinor.catalog;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CatalogSearchTest
{
	@Test
	public void filtersByNamePoolAndMergedUnlockStatus()
	{
		CatalogEntry aggie = new CatalogEntry(1, new HashSet<>(Arrays.asList(1L, 2L)), "Aggie",
			Collections.singleton(120), true);
		CatalogEntry monster = new CatalogEntry(3, "Abyssal demon", Collections.singleton(10), false);
		Catalog catalog = new Catalog(Arrays.asList(aggie, monster));
		assertEquals("Aggie", CatalogSearch.filter(catalog, Collections.singleton(2L),
			" AGG ", CatalogSearch.Status.UNLOCKED, true).get(0).getName());
		assertEquals(0, CatalogSearch.filter(catalog, Collections.singleton(2L),
			"", CatalogSearch.Status.LOCKED, true).size());
		assertEquals("Abyssal demon", CatalogSearch.filter(catalog, Collections.singleton(2L),
			"", CatalogSearch.Status.LOCKED, false).get(0).getName());
	}
}
