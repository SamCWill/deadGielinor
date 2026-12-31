package com.deadgielinor.catalog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class CatalogLoader
{
	private CatalogLoader()
	{
	}

	public static Catalog load(Reader reader) throws IOException
	{
		try
		{
			JsonObject root = new JsonParser().parse(reader).getAsJsonObject();
			if (integer(root.get("schemaVersion")) != 1)
			{
				throw new IllegalArgumentException("Unsupported catalog schema");
			}
			JsonArray entries = root.getAsJsonArray("entries");
			List<CatalogEntry> parsed = new ArrayList<>();
			for (JsonElement element : entries)
			{
				JsonObject entry = element.getAsJsonObject();
				long pageId = integer(entry.get("pageId"));
				JsonElement name = entry.get("name");
				JsonElement freeToPlay = entry.get("freeToPlay");
				if (name == null || !name.isJsonPrimitive() || !name.getAsJsonPrimitive().isString()
					|| freeToPlay == null || !freeToPlay.isJsonPrimitive()
					|| !freeToPlay.getAsJsonPrimitive().isBoolean())
				{
					throw new IllegalArgumentException("Invalid entry name or pool");
				}
				Set<Integer> npcIds = new LinkedHashSet<>();
				for (JsonElement id : entry.getAsJsonArray("npcIds"))
				{
					int value = Math.toIntExact(integer(id));
					if (!npcIds.add(value))
					{
						throw new IllegalArgumentException("Duplicate NPC ID in entry");
					}
				}
				Set<Long> pageIds = new LinkedHashSet<>();
				for (JsonElement page : entry.getAsJsonArray("wikiPages"))
				{
					if (!pageIds.add(integer(page.getAsJsonObject().get("pageId"))))
					{
						throw new IllegalArgumentException("Duplicate wiki page in entry");
					}
				}
				List<CatalogEntry.Member> members = new ArrayList<>();
				if (entry.has("members"))
				{
					for (JsonElement item : entry.getAsJsonArray("members"))
					{
						JsonObject member = item.getAsJsonObject();
						JsonElement memberName = member.get("name");
						if (memberName == null || !memberName.isJsonPrimitive())
						{
							throw new IllegalArgumentException("Invalid group member");
						}
						members.add(new CatalogEntry.Member(integer(member.get("pageId")), memberName.getAsString()));
					}
				}
				parsed.add(new CatalogEntry(pageId, pageIds, name.getAsString(), npcIds,
					freeToPlay.getAsBoolean(), members));
			}
			if (parsed.isEmpty())
			{
				throw new IllegalArgumentException("Catalog is empty");
			}
			return new Catalog(parsed);
		}
		catch (JsonParseException | IllegalArgumentException | IllegalStateException | NullPointerException
			| ClassCastException | ArithmeticException ex)
		{
			throw new IOException("Invalid Dead Gielinor catalog", ex);
		}
	}

	private static long integer(JsonElement element)
	{
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
			|| !element.getAsString().matches("[0-9]+"))
		{
			throw new IllegalArgumentException("Expected a non-negative integer");
		}
		return Long.parseLong(element.getAsString());
	}
}
