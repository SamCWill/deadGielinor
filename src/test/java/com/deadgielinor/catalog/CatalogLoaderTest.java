package com.deadgielinor.catalog;

import java.io.IOException;
import java.io.StringReader;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class CatalogLoaderTest
{
	private static final String VALID = "{\"schemaVersion\":1,\"entries\":["
		+ "{\"pageId\":1,\"name\":\"Aggie\",\"npcIds\":[120,121],"
		+ "\"freeToPlay\":true,\"wikiPages\":[{\"pageId\":1},{\"pageId\":2}]}]}";

	@Test
	public void loadsIdsAndReviewedAliases() throws Exception
	{
		Catalog catalog = CatalogLoader.load(new StringReader(VALID));
		assertEquals("Aggie", catalog.getByNpcId(121).getName());
		assertTrue(catalog.getByNpcId(120).getPageIds().contains(2L));
	}

	@Test
	public void rejectsInvalidSchemaAndNumbers()
	{
		assertThrows(IOException.class,
			() -> CatalogLoader.load(new StringReader(VALID.replace("\"schemaVersion\":1", "\"schemaVersion\":2"))));
		assertThrows(IOException.class,
			() -> CatalogLoader.load(new StringReader("{\"schemaVersion\":1,\"entries\":[]}")));
	}
}
