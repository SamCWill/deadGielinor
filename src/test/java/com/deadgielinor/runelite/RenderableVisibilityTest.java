package com.deadgielinor.runelite;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import java.util.Collections;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Player;
import net.runelite.api.gameval.NpcID;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class RenderableVisibilityTest
{
	@Test
	public void appliesPlayerAndCompanionExceptions()
	{
		Client client = mock(Client.class);
		Player local = mock(Player.class);
		Player friend = mock(Player.class);
		when(client.getLocalPlayer()).thenReturn(local);
		when(friend.getName()).thenReturn("Friend");
		when(friend.isFriend()).thenReturn(true);
		Catalog catalog = new Catalog(Collections.emptyList());
		RenderableVisibility filter = new RenderableVisibility(client, catalog, player -> false);
		assertTrue(filter.shouldDraw(local, Collections.emptySet(), Collections.emptySet(), true, true, false));
		assertTrue(filter.shouldDraw(friend, Collections.emptySet(), Collections.emptySet(), true, true, false));
		assertFalse(filter.shouldDraw(friend, Collections.emptySet(), Collections.emptySet(), false, true, false));

		NPC pet = mock(NPC.class);
		NPCComposition composition = mock(NPCComposition.class);
		when(pet.getComposition()).thenReturn(composition);
		when(composition.isFollower()).thenReturn(true);
		assertFalse(filter.shouldDraw(pet, Collections.emptySet(), Collections.emptySet(), true, true, false));
		when(client.getFollower()).thenReturn(pet);
		assertTrue(filter.shouldDraw(pet, Collections.emptySet(), Collections.emptySet(), true, true, false));
	}

	@Test
	public void usesTransformedNpcIdAndHidesUnknownThrallOwner()
	{
		Client client = mock(Client.class);
		NPC npc = mock(NPC.class);
		NPCComposition transformed = mock(NPCComposition.class);
		when(npc.getId()).thenReturn(999);
		when(npc.getTransformedComposition()).thenReturn(transformed);
		when(transformed.getId()).thenReturn(120);
		Catalog catalog = new Catalog(Collections.singletonList(new CatalogEntry(1, "Aggie",
			Collections.singleton(120), true)));
		RenderableVisibility filter = new RenderableVisibility(client, catalog, player -> false);
		assertFalse(filter.shouldDraw(npc, Collections.emptySet(), Collections.emptySet(), true, true, false));
		assertTrue(filter.shouldDraw(npc, Collections.singleton(1L), Collections.emptySet(), true, true, false));
		when(client.getFollower()).thenReturn(npc);
		assertTrue(filter.shouldDraw(npc, Collections.emptySet(), Collections.emptySet(), true, true, false));
		when(client.getFollower()).thenReturn(null);
		when(transformed.getId()).thenReturn(NpcID.ARCEUUS_THRALL_GHOST_LESSER);
		assertFalse(filter.shouldDraw(npc, Collections.emptySet(), Collections.emptySet(), true, true, false));
	}
}
