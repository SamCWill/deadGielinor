package com.deadgielinor.runelite;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import com.deadgielinor.catalog.CatalogLoader;
import com.deadgielinor.catalog.CatalogSearch;
import com.deadgielinor.progression.ChallengeSession;
import com.deadgielinor.progression.ProfileStore;
import com.deadgielinor.progression.RollSource;
import com.google.gson.Gson;
import com.google.inject.Provides;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.inject.Inject;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Renderable;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.callback.Hooks;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.input.KeyManager;
import net.runelite.client.input.MouseManager;
import net.runelite.client.party.PartyService;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.Filepath;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(
	name = "Dead Gielinor",
	description = "Resurrect hidden NPCs with earned rolls",
	tags = {"challenge", "npcs", "collection"},
	internalName = "dead-gielinor"
)
public class DeadGielinorPlugin extends Plugin
{
	private static final Logger LOG = LoggerFactory.getLogger(DeadGielinorPlugin.class);
	private static final String CATALOG_RESOURCE = "/dead-gielinor-catalog.json";

	@Inject private Client client;
	@Inject private ClientThread clientThread;
	@Inject private ClientToolbar toolbar;
	@Inject private OverlayManager overlays;
	@Inject private Hooks hooks;
	@Inject private PartyService party;
	@Inject private DeadGielinorConfig config;
	@Inject private ConfigManager configManager;
	@Inject private MouseManager mouseManager;
	@Inject private KeyManager keyManager;
	@Inject private OkHttpClient http;
	@Inject private Gson gson;

	private final Hooks.RenderableDrawListener drawListener = this::shouldDraw;
	private volatile AtomicBoolean busy = new AtomicBoolean();
	private NpcImageCache images;
	private volatile CatalogWindow catalogWindow;
	private volatile RevealOverlay revealOverlay;
	private volatile boolean running;
	private volatile DeadGielinorPanel panel;
	private NavigationButton navigation;
	private volatile Catalog catalog;
	private volatile ChallengeSession session;
	private volatile RenderableVisibility visibility;
	private boolean failed;
	private long lastAccount = -1;
	private Map<String, Integer> lastLevels;
	private Map<RollSource, Integer> lastCompletions;
	private boolean lastMainGame;
	private boolean lastTutorialComplete;
	private String pendingWinner;

	@Provides
	DeadGielinorConfig provideConfig(ConfigManager manager)
	{
		return manager.getConfig(DeadGielinorConfig.class);
	}

	@Override
	protected void startUp() throws IOException
	{
		Filepath data = dataDirectory();
		running = true;
		failed = false;
		busy = new AtomicBoolean();
		catalog = loadCatalog();
		if (catalog != null)
		{
			Map<String, Integer> startingLevels = RuneLiteProgress.startingLevels();
			ProfileStore store = new ProfileStore(data, startingLevels);
			session = new ChallengeSession(store, startingLevels, catalog, new Random());
			visibility = new RenderableVisibility(client, catalog,
				player -> party.isInParty() && party.getMemberByDisplayName(player.getName()) != null);
		}
		images = new NpcImageCache(http, gson, data.joinSegment("images"), () -> config.showImages());
		catalogWindow = new CatalogWindow(client, images);
		revealOverlay = new RevealOverlay(client, images);
		overlays.add(catalogWindow);
		overlays.add(revealOverlay);
		// The reveal is drawn above the catalog, so it also receives input first.
		mouseManager.registerMouseListener(revealOverlay);
		mouseManager.registerMouseListener(catalogWindow);
		mouseManager.registerMouseWheelListener(catalogWindow);
		keyManager.registerKeyListener(revealOverlay);
		keyManager.registerKeyListener(catalogWindow);
		hooks.registerRenderableDrawListener(drawListener);
		SwingUtilities.invokeLater(() ->
		{
			if (!running)
			{
				return;
			}
			panel = new DeadGielinorPanel(this, catalogWindow);
			navigation = NavigationButton.builder().tooltip("Dead Gielinor").icon(icon()).panel(panel).build();
			toolbar.addNavigation(navigation);
			updatePanel(catalog == null ? "Reviewed catalog unavailable" : null);
		});
	}

	@Override
	protected void shutDown()
	{
		running = false;
		hooks.unregisterRenderableDrawListener(drawListener);
		mouseManager.unregisterMouseListener(revealOverlay);
		mouseManager.unregisterMouseListener(catalogWindow);
		mouseManager.unregisterMouseWheelListener(catalogWindow);
		keyManager.unregisterKeyListener(revealOverlay);
		keyManager.unregisterKeyListener(catalogWindow);
		overlays.remove(catalogWindow);
		overlays.remove(revealOverlay);
		catalogWindow.setOpen(false);
		revealOverlay.clear();
		images.shutDown();
		if (session != null)
		{
			session.pause();
		}
		session = null;
		visibility = null;
		catalog = null;
		lastLevels = null;
		lastAccount = -1;
		pendingWinner = null;
		SwingUtilities.invokeLater(() ->
		{
			if (navigation != null)
			{
				toolbar.removeNavigation(navigation);
				navigation = null;
			}
			panel = null;
		});
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		ChallengeSession current = session;
		GameState state = event.getGameState();
		// LOADING happens on every region change, so it must not pause the challenge.
		if (state != GameState.LOGGED_IN && state != GameState.LOADING && current != null)
		{
			current.pause();
			lastLevels = null;
			lastAccount = -1;
			pendingWinner = null;
			revealOverlay.clear();
			catalogWindow.setOpen(false);
			updatePanel("Waiting for account");
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		ChallengeSession current = session;
		if (!running || current == null || failed || client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}
		long account = client.getAccountHash();
		boolean mainGame = RuneLiteProgress.isMainGame(client.getWorldType());
		boolean tutorialComplete = mainGame && Quest.LEARNING_THE_ROPES.getState(client) == QuestState.FINISHED;
		Map<String, Integer> levels = RuneLiteProgress.currentLevels(client);
		Map<RollSource, Integer> completions = RuneLiteProgress.currentCompletions(client);
		if (account != lastAccount || mainGame != lastMainGame || tutorialComplete != lastTutorialComplete
			|| !levels.equals(lastLevels) || !completions.equals(lastCompletions)
			|| !current.getSnapshot().isPresent())
		{
			try
			{
				boolean accountChanged = account != lastAccount;
				current.refresh(account, true, mainGame, tutorialComplete, levels, completions);
				if (!running || session != current)
				{
					current.pause();
					return;
				}
				if (accountChanged || !current.getSnapshot().isPresent())
				{
					pendingWinner = null;
					revealOverlay.clear();
				}
				lastAccount = account;
				lastMainGame = mainGame;
				lastTutorialComplete = tutorialComplete;
				lastLevels = levels;
				lastCompletions = completions;
				updatePanel(current.getSnapshot().isPresent() ? null : "Waiting for main-game account");
			}
			catch (IOException ex)
			{
				storageFailure(current, ex);
			}
		}
		if (pendingWinner != null && revealOverlay.isRevealed())
		{
			notifyPlayer("Resurrected: " + pendingWinner);
			pendingWinner = null;
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if ("deadgielinor".equals(event.getGroup()))
		{
			if ("downloadWikiImages".equals(event.getKey()) && images != null)
			{
				images.downloadsSettingChanged();
			}
			updatePanel(catalog == null ? "Reviewed catalog unavailable" : null);
		}
	}

	void requestRoll()
	{
		ChallengeSession current = session;
		ChallengeSession.Snapshot snapshot = current == null ? null : current.getSnapshot().orElse(null);
		AtomicBoolean actionLock = busy;
		if (snapshot == null || !actionLock.compareAndSet(false, true))
		{
			return;
		}
		clientThread.invokeLater(() ->
		{
			try
			{
				if (!isCurrent(current, snapshot))
				{
					notifyPlayer("Account state changed; please retry.");
					return;
				}
				if (pendingWinner != null)
				{
					notifyPlayer("Wait for the current reveal to finish.");
					return;
				}
				boolean freePool = config.freePool();
				Catalog currentCatalog = catalog;
				if (currentCatalog == null)
				{
					return;
				}
				CatalogEntry winner = current.roll(freePool, cheapUnlocks());
				// Any NPC can be a silhouette, which gives the most cached pictures to choose from.
				List<CatalogEntry> decoys = new ArrayList<>(currentCatalog.getEntries());
				Collections.shuffle(decoys);
				catalogWindow.setOpen(false);
				revealOverlay.start(decoys, winner);
				pendingWinner = winner.getMembers().isEmpty() ? winner.getName()
					: winner.getName() + " (" + winner.getMembers().size() + " NPCs, listed in the catalog)";
				updatePanel(null);
			}
			catch (IllegalStateException ex)
			{
				notifyPlayer(ex.getMessage());
			}
			catch (IOException ex)
			{
				storageFailure(current, ex);
			}
			finally
			{
				actionLock.set(false);
			}
		});
	}

	void setCheapUnlocks(int value)
	{
		configManager.setConfiguration("deadgielinor", "cheapUnlocks", value);
	}

	private int cheapUnlocks()
	{
		int value = config == null ? DeadGielinorConfig.DEFAULT_CHEAP_UNLOCKS : config.cheapUnlocks();
		return Math.max(0, Math.min(DeadGielinorConfig.MAX_CHEAP_UNLOCKS, value));
	}

	void requestReset()
	{
		ChallengeSession current = session;
		ChallengeSession.Snapshot snapshot = current == null ? null : current.getSnapshot().orElse(null);
		AtomicBoolean actionLock = busy;
		if (snapshot == null || JOptionPane.showConfirmDialog(panel,
			"Reset this account's unlocks and history? Current skills, quest points, diary and combat tasks will be credited again.",
			"Reset Dead Gielinor", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION
			|| !actionLock.compareAndSet(false, true))
		{
			return;
		}
		clientThread.invokeLater(() ->
		{
			try
			{
				if (isCurrent(current, snapshot))
				{
					current.reset();
					pendingWinner = null;
					revealOverlay.clear();
					updatePanel(null);
					notifyPlayer("Progress reset.");
				}
				else
				{
					notifyPlayer("Account state changed; please retry.");
				}
			}
			catch (IOException ex)
			{
				storageFailure(current, ex);
			}
			finally
			{
				actionLock.set(false);
			}
		});
	}

	private boolean isCurrent(ChallengeSession current, ChallengeSession.Snapshot snapshot)
	{
		return running && session == current && client.getGameState() == GameState.LOGGED_IN
			&& client.getAccountHash() == snapshot.getAccountHash()
			&& RuneLiteProgress.isMainGame(client.getWorldType())
			&& Quest.LEARNING_THE_ROPES.getState(client) == QuestState.FINISHED
			&& current.getSnapshot().orElse(null) == snapshot;
	}

	private boolean shouldDraw(Renderable renderable, boolean drawingUi)
	{
		ChallengeSession current = session;
		ChallengeSession.Snapshot snapshot = current == null ? null : current.getSnapshot().orElse(null);
		RenderableVisibility currentVisibility = visibility;
		return panel == null || snapshot == null || currentVisibility == null
			|| client.getGameState() != GameState.LOGGED_IN
			|| client.getAccountHash() != snapshot.getAccountHash()
			|| !RuneLiteProgress.isMainGame(client.getWorldType()) || currentVisibility.shouldDraw(renderable,
			snapshot.getUnlockedPages(), snapshot.getRetainedNpcIds(),
			config.showFriends(), config.showParty(), config.showOthers());
	}

	private void updatePanel(String message)
	{
		DeadGielinorPanel currentPanel = panel;
		ChallengeSession current = session;
		Catalog currentCatalog = catalog;
		ChallengeSession.Snapshot snapshot = current == null ? null : current.getSnapshot().orElse(null);
		CatalogWindow window = catalogWindow;
		if (window != null)
		{
			window.setData(currentCatalog, snapshot);
		}
		if (currentPanel != null)
		{
			List<CatalogEntry> pool = snapshot == null || currentCatalog == null ? Collections.emptyList()
				: CatalogSearch.filter(currentCatalog, snapshot.getUnlockedPages(), "",
					CatalogSearch.Status.LOCKED, config.freePool());
			boolean hasLocked = !pool.isEmpty();
			int threshold = cheapUnlocks();
			int cost = snapshot == null ? 1 : snapshot.getState().nextUnlockCost(threshold);
			boolean canRoll = snapshot != null && snapshot.getState().getAvailableRolls() >= cost && hasLocked;
			String text = message != null ? message : snapshot == null ? "Waiting for account"
				: !hasLocked ? "Pool exhausted; points: " + snapshot.getState().getAvailableRolls()
				: "Points: " + snapshot.getState().getAvailableRolls() + " | Next: " + cost;
			currentPanel.update(snapshot, text, canRoll, threshold);
		}
	}

	private void storageFailure(ChallengeSession affected, IOException ex)
	{
		LOG.error("Dead Gielinor progress could not be saved or loaded", ex);
		if (!running || session != affected)
		{
			return;
		}
		failed = true;
		affected.pause();
		pendingWinner = null;
		revealOverlay.clear();
		updatePanel("Storage error; restart plugin");
		notifyPlayer("Storage error; challenge paused. Check RuneLite logs.");
	}

	private void notifyPlayer(String message)
	{
		client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Dead Gielinor: " + message, null);
	}

	private Catalog loadCatalog()
	{
		InputStream input = catalogInput();
		if (input == null)
		{
			LOG.warn("Dead Gielinor is inactive because its reviewed catalog is missing");
			return null;
		}
		try (InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8))
		{
			return CatalogLoader.load(reader);
		}
		catch (IOException ex)
		{
			LOG.error("Dead Gielinor is inactive because its catalog is invalid", ex);
			return null;
		}
	}

	InputStream catalogInput()
	{
		return DeadGielinorPlugin.class.getResourceAsStream(CATALOG_RESOURCE);
	}

	Filepath dataDirectory() throws IOException
	{
		return getPluginDirectory();
	}

	private static BufferedImage icon()
	{
		BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.LIGHT_GRAY);
		graphics.fillOval(4, 1, 8, 8);
		graphics.fillRoundRect(2, 9, 12, 6, 4, 4);
		graphics.dispose();
		return image;
	}
}
