package com.deadgielinor.runelite;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

@ConfigGroup("deadgielinor")
public interface DeadGielinorConfig extends Config
{
	int DEFAULT_CHEAP_UNLOCKS = 1000;
	int MAX_CHEAP_UNLOCKS = 10000;

	@Range(min = 0, max = MAX_CHEAP_UNLOCKS)
	@ConfigItem(keyName = "cheapUnlocks", name = "One-point unlocks",
		description = "Number of unlocks costing one point before the price rises to two.", position = 0)
	default int cheapUnlocks()
	{
		return DEFAULT_CHEAP_UNLOCKS;
	}

	@ConfigItem(keyName = "freePool", name = "Free-to-play pool",
		description = "Only roll NPCs reviewed as available in free-to-play.", position = 1)
	default boolean freePool()
	{
		return false;
	}

	@ConfigItem(keyName = "showFriends", name = "Show friends",
		description = "Show friends even when other players are hidden.", position = 2)
	default boolean showFriends()
	{
		return true;
	}

	@ConfigItem(keyName = "showParty", name = "Show party",
		description = "Show party members even when other players are hidden.", position = 3)
	default boolean showParty()
	{
		return true;
	}

	@ConfigItem(keyName = "showOthers", name = "Show other players",
		description = "Show all other players.", position = 4)
	default boolean showOthers()
	{
		return false;
	}

	@ConfigItem(keyName = "downloadWikiImages", name = "Download NPC pictures",
		description = "Download NPC pictures from the OSRS Wiki for the catalog and reveal.",
		warning = "Enabling this downloads pictures from the OSRS Wiki. Requests disclose your IP address, "
			+ "NPC wiki page IDs and requested image names to the wiki and its image hosts.",
		position = 5)
	default boolean showImages()
	{
		return false;
	}
}
