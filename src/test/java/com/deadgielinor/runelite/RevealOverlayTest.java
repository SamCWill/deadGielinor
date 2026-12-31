package com.deadgielinor.runelite;

import com.deadgielinor.catalog.CatalogEntry;
import com.deadgielinor.catalog.CatalogLoader;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import javax.swing.JPanel;
import net.runelite.api.Client;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class RevealOverlayTest
{
	@Test
	public void spinShowsTheWinnerAmongCachedPicturesOnly() throws Exception
	{
		StringBuilder json = new StringBuilder("{\"schemaVersion\":1,\"entries\":[");
		for (int id = 1; id <= 40; id++)
		{
			json.append(id == 1 ? "" : ",").append("{\"pageId\":").append(id).append(",\"name\":\"Npc").append(id)
				.append("\",\"npcIds\":[").append(id).append("],\"freeToPlay\":true,")
				.append("\"wikiPages\":[{\"pageId\":").append(id).append("}]}");
		}
		List<CatalogEntry> pool = new ArrayList<>(CatalogLoader.load(new StringReader(json.append("]}").toString()))
			.getEntries());
		CatalogEntry winner = pool.stream().filter(entry -> entry.getPageId() == 40).findFirst().get();
		NpcImageCache images = mock(NpcImageCache.class);
		Set<Long> cached = LongStream.rangeClosed(11, 35).boxed().collect(Collectors.toSet());
		when(images.cachedPageIds()).thenReturn(cached);

		new RevealOverlay(mock(Client.class), images, () -> 0L).start(pool, winner);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Collection<Long>> requested = ArgumentCaptor.forClass(Collection.class);
		verify(images).request(requested.capture());
		Set<Long> ids = new HashSet<>(requested.getValue());
		assertEquals(6, ids.size());
		assertTrue(ids.remove(40L));
		assertTrue(cached.containsAll(ids));
	}

	@Test
	public void theResurrectedNpcStaysUntilTheNextClick() throws Exception
	{
		CatalogEntry npc = CatalogLoader.load(new StringReader("{\"schemaVersion\":1,\"entries\":[{\"pageId\":1,"
			+ "\"name\":\"Hans\",\"npcIds\":[1],\"freeToPlay\":true,"
			+ "\"wikiPages\":[{\"pageId\":1}]}]}")).getEntries().iterator().next();
		Client client = mock(Client.class);
		when(client.getCanvasWidth()).thenReturn(765);
		when(client.getCanvasHeight()).thenReturn(503);
		NpcImageCache images = mock(NpcImageCache.class);
		when(images.isSettled(1L)).thenReturn(true);
		AtomicLong now = new AtomicLong();
		RevealOverlay reveal = new RevealOverlay(client, images, now::get);
		reveal.start(Collections.singletonList(npc), npc);
		render(reveal);

		// Clicks reach the game while the circle is still spinning.
		assertFalse(click(reveal).isConsumed());
		assertFalse(reveal.isRevealed());

		now.addAndGet(TimeUnit.MINUTES.toNanos(10));
		render(reveal);
		assertTrue(reveal.isRevealed());
		assertTrue(click(reveal).isConsumed());

		render(reveal);
		assertFalse(click(reveal).isConsumed());
	}

	private static MouseEvent click(RevealOverlay reveal)
	{
		return reveal.mousePressed(new MouseEvent(new JPanel(), MouseEvent.MOUSE_PRESSED, 0, 0, 5, 5, 1, false,
			MouseEvent.BUTTON1));
	}

	private static void render(RevealOverlay reveal)
	{
		Graphics2D graphics = new BufferedImage(765, 503, BufferedImage.TYPE_INT_ARGB).createGraphics();
		reveal.render(graphics);
		graphics.dispose();
	}
}
