package com.deadgielinor.runelite;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogLoader;
import com.deadgielinor.progression.ChallengeSession;
import com.deadgielinor.progression.ProfileStore;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.util.Map;
import java.util.Random;
import javax.swing.JPanel;
import net.runelite.api.Client;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CatalogWindowTest
{
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void buttonsPageAndFilterTheCardsAndOnlyConsumeClicksOnTheWindow() throws Exception
	{
		StringBuilder entries = new StringBuilder();
		for (int i = 1; i <= 25; i++)
		{
			entries.append(i == 1 ? "" : ",").append("{\"pageId\":").append(i).append(",\"name\":\"NPC ").append(i)
				.append("\",\"npcIds\":[").append(i).append("],\"freeToPlay\":true,")
				.append("\"wikiPages\":[{\"pageId\":").append(i).append("}]}");
		}
		Catalog catalog = CatalogLoader.load(new StringReader("{\"schemaVersion\":1,\"entries\":[" + entries + "]}"));
		Map<String, Integer> levels = new java.util.LinkedHashMap<>(RuneLiteProgress.startingLevels());
		ChallengeSession session = new ChallengeSession(
			new ProfileStore(net.runelite.client.util.Filepath.Unchecked.getRooted(temp.getRoot().toPath()), levels),
			levels, catalog, new Random(1));
		levels.put("ATTACK", 2);
		session.refresh(1, true, true, true, levels);
		session.roll(false, 1000);

		Client client = mock(Client.class);
		// Room for five columns and two rows.
		when(client.getCanvasWidth()).thenReturn(765);
		when(client.getCanvasHeight()).thenReturn(503);
		CatalogWindow window = new CatalogWindow(client, mock(NpcImageCache.class));
		window.setData(catalog, session.getSnapshot().get());
		window.setOpen(true);
		render(window);

		assertEquals(25, window.getResultCount());
		assertTrue(click(window, CatalogWindow.Control.NEXT).isConsumed());
		render(window);
		click(window, CatalogWindow.Control.NEXT);
		render(window);
		assertEquals(2, window.getPage());
		assertTrue(window.getControl(CatalogWindow.Control.NEXT) == null);

		click(window, CatalogWindow.Control.UNLOCKED);
		render(window);
		assertEquals(0, window.getPage());
		assertEquals(1, window.getResultCount());
		click(window, CatalogWindow.Control.LOCKED);
		assertEquals(24, window.getResultCount());
		click(window, CatalogWindow.Control.HISTORY);
		assertEquals(1, window.getResultCount());

		render(window);
		click(window, CatalogWindow.Control.ALL);
		render(window);
		click(window, CatalogWindow.Control.SEARCH);
		for (char typed : "npc 2x\b".toCharArray())
		{
			KeyEvent event = new KeyEvent(new JPanel(), KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, typed);
			window.keyTyped(event);
			assertTrue(event.isConsumed());
		}
		assertEquals("npc 2", window.getQuery());
		// "NPC 2" and "NPC 20" to "NPC 25".
		assertEquals(7, window.getResultCount());
		render(window);
		click(window, CatalogWindow.Control.CLEAR_SEARCH);
		assertEquals(25, window.getResultCount());
		KeyEvent escape = new KeyEvent(new JPanel(), KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ESCAPE,
			KeyEvent.CHAR_UNDEFINED);
		window.keyPressed(escape);
		assertTrue(window.isOpen());


		assertFalse(press(window, 2, 2).isConsumed());
		render(window);
		click(window, CatalogWindow.Control.CLOSE);
		assertFalse(window.isOpen());
	}

	@Test
	public void searchingForAMemberFindsItsGroupAndClickingItListsEveryMember() throws Exception
	{
		Catalog catalog = CatalogLoader.load(new StringReader("{\"schemaVersion\":1,\"entries\":["
			+ "{\"pageId\":1,\"name\":\"Hans\",\"npcIds\":[1],\"freeToPlay\":true,"
			+ "\"wikiPages\":[{\"pageId\":1}]},"
			+ "{\"pageId\":2,\"name\":\"Werewolves\",\"npcIds\":[2,3],\"freeToPlay\":false,"
			+ "\"wikiPages\":[{\"pageId\":2},{\"pageId\":3}],"
			+ "\"members\":[{\"pageId\":2,\"name\":\"Alexis\"},{\"pageId\":3,\"name\":\"Boris\"}]}]}"));
		Map<String, Integer> levels = new java.util.LinkedHashMap<>(RuneLiteProgress.startingLevels());
		ChallengeSession session = new ChallengeSession(
			new ProfileStore(net.runelite.client.util.Filepath.Unchecked.getRooted(temp.getRoot().toPath()), levels),
			levels, catalog, new Random(1));
		session.refresh(1, true, true, true, levels);
		Client client = mock(Client.class);
		when(client.getCanvasWidth()).thenReturn(765);
		when(client.getCanvasHeight()).thenReturn(503);
		CatalogWindow window = new CatalogWindow(client, mock(NpcImageCache.class));
		window.setData(catalog, session.getSnapshot().get());
		window.setOpen(true);
		render(window);
		click(window, CatalogWindow.Control.SEARCH);
		for (char typed : "bori".toCharArray())
		{
			window.keyTyped(new KeyEvent(new JPanel(), KeyEvent.KEY_TYPED, 0, 0, KeyEvent.VK_UNDEFINED, typed));
		}
		assertEquals(1, window.getResultCount());
		assertEquals("Werewolves", window.getResultName(0));
		render(window);

		Rectangle card = window.getGroupCard("Werewolves");
		press(window, (int) card.getCenterX(), (int) card.getCenterY());
		assertEquals(2, window.getResultCount());
		assertEquals("Boris", window.getResultName(0));
		assertEquals("Alexis", window.getResultName(1));
		render(window);

		click(window, CatalogWindow.Control.BACK);
		assertEquals("Werewolves", window.getResultName(0));
		assertEquals("bori", window.getQuery());
	}

	private static MouseEvent click(CatalogWindow window, CatalogWindow.Control control)
	{
		Rectangle bounds = window.getControl(control);
		return press(window, (int) bounds.getCenterX(), (int) bounds.getCenterY());
	}

	private static MouseEvent press(CatalogWindow window, int x, int y)
	{
		return window.mousePressed(new MouseEvent(new JPanel(), MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false,
			MouseEvent.BUTTON1));
	}

	private static void render(CatalogWindow window)
	{
		Graphics2D graphics = new BufferedImage(765, 503, BufferedImage.TYPE_INT_ARGB).createGraphics();
		window.render(graphics);
		graphics.dispose();
	}
}
