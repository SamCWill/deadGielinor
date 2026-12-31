package com.deadgielinor.runelite;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup("deadgielinor")
public interface DeadGielinorConfig extends Config
{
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

	@ConfigItem(keyName = "showImages", name = "Show NPC pictures",
		description = "Download NPC pictures from the OSRS Wiki for the catalog and reveal.", position = 5)
	default boolean showImages()
	{
		return true;
	}
}
