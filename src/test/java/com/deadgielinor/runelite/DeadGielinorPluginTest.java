package com.deadgielinor.runelite;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import com.deadgielinor.catalog.CatalogLoader;
import com.deadgielinor.progression.ChallengeSession;
import com.deadgielinor.progression.ProfileStore;
import com.google.gson.Gson;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseManager;
import okhttp3.OkHttpClient;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.EnumSet;
import java.util.Map;
import java.util.Random;
import javax.swing.JButton;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Skill;
import net.runelite.api.WorldType;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.callback.Hooks;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.party.PartyService;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

public class DeadGielinorPluginTest
{
	private static final CatalogEntry NPC_ENTRY =
		new CatalogEntry(1, "NPC", java.util.Collections.singleton(120), true);

	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void imageDownloadsRequireOptInWithNetworkDisclosure() throws Exception
	{
		DeadGielinorConfig config = new DeadGielinorConfig() {};
		assertFalse(config.showImages());
		String warning = DeadGielinorConfig.class.getMethod("showImages").getAnnotation(ConfigItem.class).warning();
		assertTrue(warning.contains("IP address"));
		assertTrue(warning.contains("page IDs"));
		assertTrue(warning.contains("image names"));
	}

	@Test
	public void sidebarThresholdPersistsEditsAndReflectsExternalChanges() throws Exception
	{
		DeadGielinorPlugin plugin = new DeadGielinorPlugin();
		ConfigManager configManager = mock(ConfigManager.class);
		set(plugin, "configManager", configManager);
		DeadGielinorPanel[] panel = new DeadGielinorPanel[1];
		SwingUtilities.invokeAndWait(() -> panel[0] = new DeadGielinorPanel(plugin, mock(CatalogWindow.class)));
		JSpinner spinner = findSpinner(panel[0]);
		assertNotNull(spinner);
		assertEquals(1000, spinner.getValue());
		SwingUtilities.invokeAndWait(() -> spinner.setValue(500));
		verify(configManager).setConfiguration("deadgielinor", "cheapUnlocks", 500);
		panel[0].update(null, "Waiting", false, 1500);
		SwingUtilities.invokeAndWait(() -> {});
		assertEquals(1500, spinner.getValue());
		verifyNoMoreInteractions(configManager);
	}

	@Test
	public void packagedCatalogLoads() throws Exception
	{
		try (InputStream input = new DeadGielinorPlugin().catalogInput())
		{
			assertNotNull(input);
			CatalogLoader.load(new InputStreamReader(input, StandardCharsets.UTF_8));
		}
	}

	@Test
	public void missingOrInvalidCatalogNeverActivatesVisibility() throws Exception
	{
		for (boolean missing : new boolean[]{true, false})
		{
			DeadGielinorPlugin plugin = new FixturePlugin(
				missing ? null : new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)), data());
			Hooks hooks = mock(Hooks.class);
			set(plugin, "client", mock(Client.class));
			set(plugin, "hooks", hooks);
			set(plugin, "toolbar", mock(ClientToolbar.class));
			set(plugin, "overlays", mock(OverlayManager.class));
			setInput(plugin);
			plugin.startUp();
			SwingUtilities.invokeAndWait(() -> {});
			try
			{
				assertEquals(null, get(plugin, "session"));
				plugin.onGameTick(new GameTick());
				assertTrue(listenerValue(hooks).draw(mock(NPC.class), false));
			}
			finally
			{
				plugin.shutDown();
				SwingUtilities.invokeAndWait(() -> {});
			}
		}
	}

	@Test
	public void registersHooksAndAppliesCommittedProgressOnlyForActiveAccount() throws Exception
	{
		DeadGielinorPlugin plugin = new FixturePlugin(
			DeadGielinorPluginTest.class.getResourceAsStream("test-catalog.json"), data());
		Client client = mock(Client.class);
		ClientThread clientThread = mock(ClientThread.class);
		Hooks hooks = mock(Hooks.class);
		ClientToolbar toolbar = mock(ClientToolbar.class);
		OverlayManager overlays = mock(OverlayManager.class);
		set(plugin, "client", client);
		set(plugin, "clientThread", clientThread);
		set(plugin, "hooks", hooks);
		set(plugin, "toolbar", toolbar);
		set(plugin, "overlays", overlays);
		set(plugin, "party", mock(PartyService.class));
		set(plugin, "config", mock(DeadGielinorConfig.class));
		setInput(plugin);
		when(client.getCanvasWidth()).thenReturn(800);
		when(client.getCanvasHeight()).thenReturn(600);
		doAnswer(invocation ->
		{
			((Runnable) invocation.getArgument(0)).run();
			return null;
		}).when(clientThread).invokeLater(any(Runnable.class));
		plugin.startUp();
		SwingUtilities.invokeAndWait(() -> {});
		try
		{
			Map<String, Integer> starting = RuneLiteProgress.startingLevels();
			ProfileStore store = new ProfileStore(data(), starting);
			ChallengeSession session = new ChallengeSession(store, starting,
				(Catalog) get(plugin, "catalog"), new Random(1));
			set(plugin, "session", session);
			ArgumentCaptor<Hooks.RenderableDrawListener> listener =
				ArgumentCaptor.forClass(Hooks.RenderableDrawListener.class);
			verify(hooks).registerRenderableDrawListener(listener.capture());
			NPC npc = mock(NPC.class);
			when(npc.getId()).thenReturn(120);
			when(npc.getComposition()).thenReturn(mock(NPCComposition.class));
			assertTrue(listener.getValue().draw(npc, false));

			when(client.getGameState()).thenReturn(GameState.LOGGED_IN);
			when(client.getAccountHash()).thenReturn(1L);
			when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
			when(client.getIntStack()).thenReturn(new int[]{0});
			when(client.getRealSkillLevel(any(Skill.class))).thenReturn(2);
			when(client.getRealSkillLevel(Skill.HITPOINTS)).thenReturn(10);
			plugin.onGameTick(new GameTick());
			assertFalse(session.getSnapshot().isPresent());
			assertTrue(listener.getValue().draw(npc, false));
			when(client.getIntStack()).thenReturn(new int[]{2});
			when(client.getRealSkillLevel(Skill.HITPOINTS)).thenReturn(0);
			plugin.onGameTick(new GameTick());
			assertFalse(session.getSnapshot().isPresent());
			when(client.getRealSkillLevel(Skill.HITPOINTS)).thenReturn(10);
			plugin.onGameTick(new GameTick());
			assertFalse(listener.getValue().draw(npc, false));
			assertFalse(listener.getValue().draw(npc, true));
			SwingUtilities.invokeAndWait(() -> {});
			Container panel = (Container) get(plugin, "panel");
			JButton rollButton = findButton(panel, "Resurrect NPC");
			assertNotNull(rollButton);
			assertTrue(rollButton.isEnabled());
			JButton catalogButton = findButton(panel, "Open catalog");
			assertNotNull(catalogButton);
			SwingUtilities.invokeAndWait(catalogButton::doClick);
			Graphics2D graphics = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB).createGraphics();
			try
			{
				assertNotNull(((CatalogWindow) get(plugin, "catalogWindow")).render(graphics));
			}
			finally
			{
				graphics.dispose();
			}

			plugin.requestRoll();
			assertTrue(listener.getValue().draw(npc, false));
			assertEquals(1, store.load(1).getUnlockHistory().size());
			assertNotNull(get(plugin, "pendingWinner"));
			when(client.getRealSkillLevel(Skill.ATTACK)).thenReturn(3);
			plugin.onGameTick(new GameTick());
			assertNotNull(get(plugin, "pendingWinner"));
			SwingUtilities.invokeAndWait(() -> {});
			assertFalse(rollButton.isEnabled());
			plugin.requestRoll();
			assertEquals(1, store.load(1).getUnlockHistory().size());

			when(client.getAccountHash()).thenReturn(2L);
			assertTrue(listener.getValue().draw(npc, false));
			plugin.onGameTick(new GameTick());
			assertFalse(listener.getValue().draw(npc, false));
			assertNull(get(plugin, "pendingWinner"));
			assertEquals(1, store.load(1).getUnlockHistory().size());
			RevealOverlay reveal = (RevealOverlay) get(plugin, "revealOverlay");
			Graphics2D revealGraphics = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB).createGraphics();
			try
			{
				assertNull(reveal.render(revealGraphics));
				reveal.start(java.util.Collections.singletonList(NPC_ENTRY), NPC_ENTRY);
				when(client.getWorldType()).thenReturn(EnumSet.of(WorldType.SEASONAL));
				assertTrue(listener.getValue().draw(npc, false));
				plugin.onGameTick(new GameTick());
				assertNull(get(plugin, "pendingWinner"));
				assertNull(reveal.render(revealGraphics));
			}
			finally
			{
				revealGraphics.dispose();
			}
			assertFalse(session.getSnapshot().isPresent());
			when(client.getWorldType()).thenReturn(EnumSet.noneOf(WorldType.class));
			plugin.onGameTick(new GameTick());
			assertFalse(listener.getValue().draw(npc, false));
			GameStateChanged loading = new GameStateChanged();
			loading.setGameState(GameState.LOADING);
			plugin.onGameStateChanged(loading);
			assertFalse(listener.getValue().draw(npc, false));
			assertTrue(session.getSnapshot().isPresent());
			GameStateChanged logout = new GameStateChanged();
			logout.setGameState(GameState.LOGIN_SCREEN);
			plugin.onGameStateChanged(logout);
			assertTrue(listener.getValue().draw(npc, false));

			reveal.start(java.util.Collections.singletonList(NPC_ENTRY), NPC_ENTRY);
			set(plugin, "pendingWinner", "NPC");
			Files.createDirectory(temp.getRoot().toPath().resolve("account-3.properties"));
			when(client.getAccountHash()).thenReturn(3L);
			plugin.onGameTick(new GameTick());
			assertFalse(session.getSnapshot().isPresent());
			assertNull(get(plugin, "pendingWinner"));
			Graphics2D failedGraphics = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB).createGraphics();
			try
			{
				assertNull(reveal.render(failedGraphics));
			}
			finally
			{
				failedGraphics.dispose();
			}
			verify(client).addChatMessage(eq(net.runelite.api.ChatMessageType.GAMEMESSAGE),
				eq(""), contains("Storage error"), isNull());
		}
		finally
		{
			plugin.shutDown();
			SwingUtilities.invokeAndWait(() -> {});
		}
		Hooks.RenderableDrawListener registered = listenerValue(hooks);
		verify(hooks).unregisterRenderableDrawListener(registered);
	}

	private static Hooks.RenderableDrawListener listenerValue(Hooks hooks)
	{
		ArgumentCaptor<Hooks.RenderableDrawListener> listener =
			ArgumentCaptor.forClass(Hooks.RenderableDrawListener.class);
		verify(hooks).registerRenderableDrawListener(listener.capture());
		return listener.getValue();
	}

	private static void set(Object object, String name, Object value) throws Exception
	{
		Field field = DeadGielinorPlugin.class.getDeclaredField(name);
		field.setAccessible(true);
		field.set(object, value);
	}

	private static void setInput(DeadGielinorPlugin plugin) throws Exception
	{
		set(plugin, "mouseManager", mock(MouseManager.class));
		set(plugin, "keyManager", mock(KeyManager.class));
		set(plugin, "gson", new Gson());
		set(plugin, "http", new OkHttpClient.Builder().addInterceptor(chain ->
		{
			throw new java.io.IOException("Tests do not use the network");
		}).build());
	}

	private static Object get(Object object, String name) throws Exception
	{
		Field field = DeadGielinorPlugin.class.getDeclaredField(name);
		field.setAccessible(true);
		return field.get(object);
	}

	private static JButton findButton(Container container, String text)
	{
		for (Component child : container.getComponents())
		{
			if (child instanceof JButton && text.equals(((JButton) child).getText()))
			{
				return (JButton) child;
			}
			if (child instanceof Container)
			{
				JButton found = findButton((Container) child, text);
				if (found != null)
				{
					return found;
				}
			}
		}
		return null;
	}

	private static JSpinner findSpinner(Container container)
	{
		for (Component child : container.getComponents())
		{
			if (child instanceof JSpinner)
			{
				return (JSpinner) child;
			}
			if (child instanceof Container)
			{
				JSpinner found = findSpinner((Container) child);
				if (found != null)
				{
					return found;
				}
			}
		}
		return null;
	}

	private Filepath data()
	{
		return Filepath.Unchecked.getRooted(temp.getRoot().toPath());
	}

	private static final class FixturePlugin extends DeadGielinorPlugin
	{
		private final InputStream input;
		private final Filepath data;

		private FixturePlugin(InputStream input, Filepath data)
		{
			this.input = input;
			this.data = data;
		}

		@Override
		InputStream catalogInput()
		{
			return input;
		}

		@Override
		Filepath dataDirectory()
		{
			return data;
		}
	}
}
