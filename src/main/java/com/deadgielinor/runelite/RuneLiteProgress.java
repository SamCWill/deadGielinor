package com.deadgielinor.runelite;

import com.deadgielinor.progression.RollSource;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.gameval.VarbitID;

public final class RuneLiteProgress
{
	private static final EnumSet<WorldType> ALTERNATE_WORLDS = EnumSet.of(
		WorldType.DEADMAN, WorldType.SEASONAL, WorldType.QUEST_SPEEDRUNNING,
		WorldType.PVP_ARENA, WorldType.LAST_MAN_STANDING, WorldType.BETA_WORLD,
		WorldType.NOSAVE_MODE, WorldType.TOURNAMENT_WORLD, WorldType.FRESH_START_WORLD);

	// Completed task counts, one varbit per diary region.
	private static final int[] DIARY_EASY = {
		VarbitID.ARDOUGNE_EASY_COUNT, VarbitID.DESERT_EASY_COUNT, VarbitID.FALADOR_EASY_COUNT,
		VarbitID.FREMENNIK_EASY_COUNT, VarbitID.KANDARIN_EASY_COUNT, VarbitID.KARAMJA_EASY_COUNT,
		VarbitID.KOUREND_EASY_COUNT, VarbitID.LUMBRIDGE_EASY_COUNT, VarbitID.MORYTANIA_EASY_COUNT,
		VarbitID.VARROCK_EASY_COUNT, VarbitID.WESTERN_EASY_COUNT, VarbitID.WILDERNESS_EASY_COUNT};
	private static final int[] DIARY_MEDIUM = {
		VarbitID.ARDOUGNE_MED_COUNT, VarbitID.DESERT_MED_COUNT, VarbitID.FALADOR_MED_COUNT,
		VarbitID.FREMENNIK_MED_COUNT, VarbitID.KANDARIN_MED_COUNT, VarbitID.KARAMJA_MED_COUNT,
		VarbitID.KOUREND_MED_COUNT, VarbitID.LUMBRIDGE_MED_COUNT, VarbitID.MORYTANIA_MED_COUNT,
		VarbitID.VARROCK_MED_COUNT, VarbitID.WESTERN_MED_COUNT, VarbitID.WILDERNESS_MED_COUNT};
	private static final int[] DIARY_HARD = {
		VarbitID.ARDOUGNE_HARD_COUNT, VarbitID.DESERT_HARD_COUNT, VarbitID.FALADOR_HARD_COUNT,
		VarbitID.FREMENNIK_HARD_COUNT, VarbitID.KANDARIN_HARD_COUNT, VarbitID.KARAMJA_HARD_COUNT,
		VarbitID.KOUREND_HARD_COUNT, VarbitID.LUMBRIDGE_HARD_COUNT, VarbitID.MORYTANIA_HARD_COUNT,
		VarbitID.VARROCK_HARD_COUNT, VarbitID.WESTERN_HARD_COUNT, VarbitID.WILDERNESS_HARD_COUNT};
	private static final int[] DIARY_ELITE = {
		VarbitID.ARDOUGNE_ELITE_COUNT, VarbitID.DESERT_ELITE_COUNT, VarbitID.FALADOR_ELITE_COUNT,
		VarbitID.FREMENNIK_ELITE_COUNT, VarbitID.KANDARIN_ELITE_COUNT, VarbitID.KARAMJA_ELITE_COUNT,
		VarbitID.KOUREND_ELITE_COUNT, VarbitID.LUMBRIDGE_ELITE_COUNT, VarbitID.MORYTANIA_ELITE_COUNT,
		VarbitID.VARROCK_ELITE_COUNT, VarbitID.WESTERN_ELITE_COUNT, VarbitID.WILDERNESS_ELITE_COUNT};

	private RuneLiteProgress()
	{
	}

	public static Map<String, Integer> startingLevels()
	{
		Map<String, Integer> levels = new LinkedHashMap<>();
		for (Skill skill : Skill.values())
		{
			levels.put(skill.name(), skill == Skill.HITPOINTS ? 10 : 1);
		}
		return levels;
	}

	public static Map<String, Integer> currentLevels(Client client)
	{
		Map<String, Integer> levels = new LinkedHashMap<>();
		for (Skill skill : Skill.values())
		{
			levels.put(skill.name(), client.getRealSkillLevel(skill));
		}
		return levels;
	}

	public static Map<RollSource, Integer> currentCompletions(Client client)
	{
		Map<RollSource, Integer> counts = new EnumMap<>(RollSource.class);
		counts.put(RollSource.QUEST_POINT, client.getVarpValue(VarPlayerID.QP));
		counts.put(RollSource.DIARY_EASY, sum(client, DIARY_EASY));
		counts.put(RollSource.DIARY_MEDIUM, sum(client, DIARY_MEDIUM));
		counts.put(RollSource.DIARY_HARD, sum(client, DIARY_HARD));
		counts.put(RollSource.DIARY_ELITE, sum(client, DIARY_ELITE));
		counts.put(RollSource.COMBAT_EASY, client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_EASY));
		counts.put(RollSource.COMBAT_MEDIUM, client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_MEDIUM));
		counts.put(RollSource.COMBAT_HARD, client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_HARD));
		counts.put(RollSource.COMBAT_ELITE, client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_ELITE));
		counts.put(RollSource.COMBAT_MASTER, client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_MASTER));
		counts.put(RollSource.COMBAT_GRANDMASTER,
			client.getVarbitValue(VarbitID.CA_TOTAL_TASKS_COMPLETED_GRANDMASTER));
		return counts;
	}

	private static int sum(Client client, int[] varbits)
	{
		int total = 0;
		for (int varbit : varbits)
		{
			total += client.getVarbitValue(varbit);
		}
		return total;
	}

	public static boolean isMainGame(Collection<WorldType> worldTypes)
	{
		if (worldTypes == null)
		{
			return false;
		}
		for (WorldType type : worldTypes)
		{
			if (ALTERNATE_WORLDS.contains(type))
			{
				return false;
			}
		}
		return true;
	}
}
