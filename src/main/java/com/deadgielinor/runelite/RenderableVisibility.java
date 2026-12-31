/*
 * Thrall identifiers are derived from RuneLite's Entity Hider.
 * Copyright (c) 2018, Lotto <https://github.com/devLotto>
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 *    list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 */
package com.deadgielinor.runelite;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.visibility.NpcVisibility;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.Renderable;
import net.runelite.api.gameval.NpcID;

public final class RenderableVisibility
{
	private static final Set<Integer> THRALLS = Set.of(
		NpcID.ARCEUUS_THRALL_GHOST_LESSER, NpcID.ARCEUUS_THRALL_GHOST_SUPERIOR,
		NpcID.ARCEUUS_THRALL_GHOST_GREATER, NpcID.ARCEUUS_THRALL_SKELETON_LESSER,
		NpcID.ARCEUUS_THRALL_SKELETON_SUPERIOR, NpcID.ARCEUUS_THRALL_SKELETON_GREATER,
		NpcID.ARCEUUS_THRALL_ZOMBIE_LESSER, NpcID.ARCEUUS_THRALL_ZOMBIE_SUPERIOR,
		NpcID.ARCEUUS_THRALL_ZOMBIE_GREATER, NpcID.THRALL_IMP_MAGIC_LESSER,
		NpcID.THRALL_IMP_MAGIC_SUPERIOR, NpcID.THRALL_IMP_MAGIC_GREATER,
		NpcID.THRALL_IMP_RANGED_LESSER, NpcID.THRALL_IMP_RANGED_SUPERIOR,
		NpcID.THRALL_IMP_RANGED_GREATER, NpcID.THRALL_IMP_MELEE_LESSER,
		NpcID.THRALL_IMP_MELEE_SUPERIOR, NpcID.THRALL_IMP_MELEE_GREATER);

	private final Client client;
	private final Catalog catalog;
	private final Predicate<Player> isPartyMember;

	public RenderableVisibility(Client client, Catalog catalog, Predicate<Player> isPartyMember)
	{
		this.client = Objects.requireNonNull(client, "client");
		this.catalog = Objects.requireNonNull(catalog, "catalog");
		this.isPartyMember = Objects.requireNonNull(isPartyMember, "isPartyMember");
	}

	public boolean shouldDraw(Renderable renderable, Set<Long> unlockedPages,
		Set<Integer> retainedNpcIds, boolean showFriends, boolean showParty, boolean showOthers)
	{
		if (renderable instanceof Player)
		{
			Player player = (Player) renderable;
			if (player == client.getLocalPlayer())
			{
				return true;
			}
			return showOthers || (player.getName() != null
				&& ((showFriends && player.isFriend()) || (showParty && isPartyMember.test(player))));
		}
		if (renderable instanceof NPC)
		{
			NPC npc = (NPC) renderable;
			NPCComposition base = npc.getComposition();
			NPCComposition transformed = npc.getTransformedComposition();
			int id = transformed == null ? npc.getId() : transformed.getId();
			boolean companion = (base != null && base.isFollower())
				|| (transformed != null && transformed.isFollower()) || THRALLS.contains(id);
			NpcVisibility.CompanionOwner owner = NpcVisibility.CompanionOwner.NOT_A_COMPANION;
			// The local follower never needs an unlock, even if its composition is not flagged as one
			if (npc == client.getFollower())
			{
				owner = NpcVisibility.CompanionOwner.LOCAL_PLAYER;
			}
			else if (companion)
			{
				owner = NpcVisibility.CompanionOwner.UNKNOWN;
			}
			return NpcVisibility.shouldShow(catalog, unlockedPages, retainedNpcIds, id, owner);
		}
		return true;
	}
}
