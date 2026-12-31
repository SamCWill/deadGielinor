package com.deadgielinor.runelite;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import com.deadgielinor.catalog.CatalogSearch;
import com.deadgielinor.progression.ChallengeSession;
import com.deadgielinor.progression.UnlockRecord;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Client;
import net.runelite.client.input.KeyListener;
import net.runelite.client.input.MouseListener;
import net.runelite.client.input.MouseWheelListener;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** Centered in-game window showing the catalog as pages of NPC cards. */
class CatalogWindow extends Overlay implements MouseListener, MouseWheelListener, KeyListener
{
	enum Tab
	{
		ALL("All"),
		UNLOCKED("Unlocked"),
		LOCKED("Locked"),
		HISTORY("History");

		private final String label;

		Tab(String label)
		{
			this.label = label;
		}
	}

	enum Control
	{
		CLOSE, ALL, UNLOCKED, LOCKED, HISTORY, FREE_ONLY, SEARCH, CLEAR_SEARCH, BACK, FIRST, PREVIOUS, NEXT, LAST
	}

	private static final int CARD_WIDTH = 120;
	private static final int CARD_HEIGHT = 164;
	private static final int GAP = 10;
	private static final int PADDING = 14;
	// Kept small enough for two rows of cards on the fixed-size client.
	private static final int HEADER = 88;
	private static final int FOOTER = 36;
	private static final int MAX_QUERY = 40;
	// A page must stay on screen this long before its pictures are requested, so flicking past costs nothing.
	private static final long SETTLE_NANOS = 300_000_000L;

	private final Client client;
	private final NpcImageCache images;

	private Catalog catalog;
	private Set<Long> unlocked;
	private List<UnlockRecord> history = Collections.emptyList();
	private List<Item> items;
	private String query = "";
	private boolean searching;
	private boolean freeOnly;
	private Tab tab = Tab.ALL;
	private int page;
	private int pageCount = 1;
	private boolean open;
	private List<Long> visiblePages = Collections.emptyList();
	private long visibleSince;
	// The group whose members are being listed, and the page of the list to return to.
	private CatalogEntry group;
	private int listPage;

	// Hit areas from the last rendered frame.
	private Rectangle window;
	private final Map<Control, Rectangle> controls = new LinkedHashMap<>();
	private final Map<Rectangle, CatalogEntry> groupCards = new LinkedHashMap<>();
	private Point hover;
	private boolean pressConsumed;

	CatalogWindow(Client client, NpcImageCache images)
	{
		this.client = client;
		this.images = images;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ALWAYS_ON_TOP);
		setPriority(Overlay.PRIORITY_HIGH);
	}

	synchronized void setData(Catalog catalog, ChallengeSession.Snapshot snapshot)
	{
		this.catalog = catalog;
		unlocked = snapshot == null ? null : snapshot.getUnlockedPages();
		history = snapshot == null ? Collections.emptyList() : snapshot.getState().getUnlockHistory();
		items = null;
		if (group != null && (snapshot == null || catalog == null || !catalog.getEntries().contains(group)))
		{
			leaveGroup();
		}
	}

	synchronized String getQuery()
	{
		return query;
	}

	synchronized void setOpen(boolean open)
	{
		this.open = open;
		if (!open)
		{
			searching = false;
			window = null;
			controls.clear();
			groupCards.clear();
			hover = null;
			visiblePages = Collections.emptyList();
		}
	}

	synchronized boolean isOpen()
	{
		return open;
	}

	synchronized int getPage()
	{
		return page;
	}

	synchronized int getResultCount()
	{
		return items().size();
	}

	synchronized String getResultName(int index)
	{
		return items().get(index).name;
	}

	synchronized Rectangle getControl(Control control)
	{
		Rectangle bounds = controls.get(control);
		return bounds == null ? null : new Rectangle(bounds);
	}

	/** Where the card of the named group was last drawn, or null. */
	synchronized Rectangle getGroupCard(String name)
	{
		return groupCards.entrySet().stream()
			.filter(card -> card.getValue().getName().equals(name))
			.map(card -> new Rectangle(card.getKey()))
			.findFirst().orElse(null);
	}

	@Override
	public synchronized Dimension render(Graphics2D graphics)
	{
		if (!open)
		{
			return null;
		}
		int canvasWidth = client.getCanvasWidth();
		int canvasHeight = client.getCanvasHeight();
		int columns = clamp((canvasWidth - 2 * PADDING - 16 + GAP) / (CARD_WIDTH + GAP), 3, 6);
		int rows = clamp((canvasHeight - HEADER - FOOTER - 16 + GAP) / (CARD_HEIGHT + GAP), 1, 3);
		int width = columns * (CARD_WIDTH + GAP) - GAP + 2 * PADDING;
		int height = HEADER + rows * (CARD_HEIGHT + GAP) - GAP + FOOTER;
		window = new Rectangle(Math.max(0, (canvasWidth - width) / 2), Math.max(0, (canvasHeight - height) / 2),
			width, height);
		controls.clear();
		groupCards.clear();

		Graphics2D g = (Graphics2D) graphics.create();
		try
		{
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(CardPainter.BACKGROUND);
			g.fillRoundRect(window.x, window.y, width, height, 16, 16);
			g.setColor(new Color(130, 110, 80));
			g.drawRoundRect(window.x, window.y, width - 1, height - 1, 16, 16);

			List<Item> current = items();
			int pageSize = columns * rows;
			pageCount = Math.max(1, (current.size() + pageSize - 1) / pageSize);
			page = clamp(page, 0, pageCount - 1);

			drawHeader(g);
			int start = page * pageSize;
			List<Item> visible = current.subList(start, Math.min(start + pageSize, current.size()));
			drawCards(g, visible, columns);
			if (visible.isEmpty())
			{
				g.setFont(FontManager.getRunescapeFont());
				CardPainter.centered(g, unlocked == null ? "Log in to a main-game account to view the catalog."
					: "No NPCs match this view.", window, Color.LIGHT_GRAY);
			}
			drawFooter(g);
		}
		finally
		{
			g.dispose();
		}
		return new Dimension(width, height);
	}

	private void drawHeader(Graphics2D g)
	{
		g.setFont(FontManager.getRunescapeBoldFont());
		String title = "Dead Gielinor";
		if (catalog != null && unlocked != null)
		{
			long count = catalog.getEntries().stream()
				.filter(entry -> isUnlocked(entry, unlocked))
				.count();
			title += " - " + count + " / " + catalog.getEntries().size() + " resurrected";
		}
		CardPainter.centered(g, title, new Rectangle(window.x, window.y + 6, window.width, 22),
			CardPainter.HIGHLIGHT);
		button(g, Control.CLOSE, "X", window.x + window.width - PADDING - 20, window.y + 7, 20, false, true);
		if (group != null)
		{
			drawGroupHeader(g);
			return;
		}

		int x = window.x + PADDING;
		int y = window.y + 32;
		for (Tab value : Tab.values())
		{
			button(g, Control.valueOf(value.name()), value.label, x, y, 66, tab == value, true);
			x += 70;
		}
		button(g, Control.FREE_ONLY, "F2P only", window.x + window.width - PADDING - 70, y, 70, freeOnly,
			tab != Tab.HISTORY);
		drawSearch(g);
	}

	private void drawGroupHeader(Graphics2D g)
	{
		button(g, Control.BACK, "< Back", window.x + PADDING, window.y + 32, 66, false, true);
		int width = window.width - 2 * PADDING;
		g.setFont(FontManager.getRunescapeBoldFont());
		CardPainter.centered(g, group.getName(), new Rectangle(window.x + PADDING, window.y + 32, width, 22),
			CardPainter.HIGHLIGHT);
		g.setFont(FontManager.getRunescapeFont());
		CardPainter.centered(g, (isUnlocked(group, unlocked) ? "Resurrected" : "Locked") + " - one unlock for "
				+ group.getMembers().size() + " NPCs",
			new Rectangle(window.x + PADDING, window.y + 58, width, 22), Color.LIGHT_GRAY);
	}

	private void drawSearch(Graphics2D g)
	{
		Rectangle field = new Rectangle(window.x + PADDING, window.y + 58, window.width - 2 * PADDING, 22);
		g.setColor(new Color(10, 10, 12));
		g.fillRoundRect(field.x, field.y, field.width, field.height, 8, 8);
		g.setColor(searching ? CardPainter.HIGHLIGHT : new Color(90, 90, 96));
		g.drawRoundRect(field.x, field.y, field.width - 1, field.height - 1, 8, 8);
		controls.put(Control.SEARCH, field);

		g.setFont(FontManager.getRunescapeFont());
		String text = query;
		// Keep the end of a long search visible while typing.
		while (!text.isEmpty() && g.getFontMetrics().stringWidth(text) > field.width - 40)
		{
			text = text.substring(1);
		}
		int baseline = field.y + 16;
		if (query.isEmpty() && !searching)
		{
			g.setColor(Color.GRAY);
			g.drawString("Click to search NPC names...", field.x + 8, baseline);
			return;
		}
		boolean cursor = searching && System.currentTimeMillis() / 500 % 2 == 0;
		g.setColor(Color.WHITE);
		g.drawString(cursor ? text + "|" : text, field.x + 8, baseline);
		if (!query.isEmpty())
		{
			button(g, Control.CLEAR_SEARCH, "x", field.x + field.width - 21, field.y + 1, 20, false, true);
		}
	}

	private void drawCards(Graphics2D g, List<Item> visible, int columns)
	{
		List<Long> pageIds = new ArrayList<>(visible.size());
		for (Item item : visible)
		{
			pageIds.add(NpcImageCache.representative(images, item.pictures));
		}
		long now = System.nanoTime();
		if (!pageIds.equals(visiblePages))
		{
			visiblePages = pageIds;
			visibleSince = now;
		}
		else if (now - visibleSince >= SETTLE_NANOS)
		{
			images.request(pageIds);
		}
		for (int i = 0; i < visible.size(); i++)
		{
			Item item = visible.get(i);
			Rectangle bounds = new Rectangle(window.x + PADDING + i % columns * (CARD_WIDTH + GAP),
				window.y + HEADER + i / columns * (CARD_HEIGHT + GAP), CARD_WIDTH, CARD_HEIGHT);
			Color accent = item.unlocked ? CardPainter.HIGHLIGHT : CardPainter.LOCKED;
			if (item.group != null)
			{
				// Edges of further cards behind this one mark it as a group.
				g.setColor(accent);
				g.drawRoundRect(bounds.x + 3, bounds.y - 3, bounds.width - 1, bounds.height - 1, 12, 12);
				groupCards.put(bounds, item.group);
			}
			CardPainter.card(g, bounds, item.name, item.footer, images.get(pageIds.get(i)), item.unlocked, accent);
			if (item.group != null && hover != null && bounds.contains(hover))
			{
				g.setColor(Color.WHITE);
				g.drawRoundRect(bounds.x + 1, bounds.y + 1, bounds.width - 3, bounds.height - 3, 12, 12);
			}
		}
	}

	private void drawFooter(Graphics2D g)
	{
		g.setFont(FontManager.getRunescapeSmallFont());
		int y = window.y + window.height - FOOTER + 8;
		int center = window.x + window.width / 2;
		button(g, Control.FIRST, "<<", center - 120, y, 30, false, page > 0);
		button(g, Control.PREVIOUS, "<", center - 86, y, 30, false, page > 0);
		CardPainter.centered(g, "Page " + (page + 1) + " / " + pageCount,
			new Rectangle(center - 52, y, 104, 20), Color.WHITE);
		button(g, Control.NEXT, ">", center + 56, y, 30, false, page < pageCount - 1);
		button(g, Control.LAST, ">>", center + 90, y, 30, false, page < pageCount - 1);
	}

	private void button(Graphics2D g, Control control, String label, int x, int y, int width,
		boolean selected, boolean enabled)
	{
		Rectangle bounds = new Rectangle(x, y, width, 20);
		boolean hovered = enabled && hover != null && bounds.contains(hover);
		g.setColor(selected ? new Color(140, 104, 40) : hovered ? new Color(80, 80, 86) : new Color(50, 50, 54));
		g.fillRoundRect(x, y, width, 20, 8, 8);
		g.setFont(FontManager.getRunescapeSmallFont());
		CardPainter.centered(g, label, bounds, enabled ? Color.WHITE : Color.GRAY);
		if (enabled)
		{
			controls.put(control, bounds);
		}
	}

	private List<Item> items()
	{
		if (items != null)
		{
			return items;
		}
		items = new ArrayList<>();
		if (catalog == null || unlocked == null)
		{
			return items;
		}
		if (group != null)
		{
			collectMembers();
			return items;
		}
		collectItems();
		return items;
	}

	private void collectItems()
	{
		String normalized = query.trim().toLowerCase(Locale.ROOT);
		if (tab == Tab.HISTORY)
		{
			Map<Long, CatalogEntry> entries = new HashMap<>();
			catalog.getEntries().forEach(entry -> entry.getPageIds().forEach(id -> entries.put(id, entry)));
			for (int i = history.size() - 1; i >= 0; i--)
			{
				UnlockRecord record = history.get(i);
				CatalogEntry entry = entries.get(record.getPageId());
				boolean grouped = entry != null && !entry.getMembers().isEmpty();
				String name = grouped ? entry.getName() : record.getName();
				if (grouped ? CatalogSearch.matches(entry, normalized)
					: CatalogSearch.contains(name, normalized))
				{
					String footer = "#" + (i + 1);
					items.add(grouped ? groupItem(entry, true, footer, normalized)
						: new Item(Collections.singletonList(record.getPageId()), name, true, footer, null));
				}
			}
			return;
		}
		for (CatalogEntry entry : CatalogSearch.filter(catalog, unlocked, query,
			CatalogSearch.Status.valueOf(tab.name()), freeOnly))
		{
			boolean isUnlocked = isUnlocked(entry, unlocked);
			String label = isUnlocked ? "Resurrected" : "Locked";
			if (entry.getMembers().isEmpty())
			{
				items.add(new Item(entry.getPicturePageIds(), entry.getName(), isUnlocked, label, null));
			}
			else
			{
				items.add(groupItem(entry, isUnlocked, (isUnlocked ? "" : "Locked - ")
					+ entry.getMembers().size() + " NPCs", normalized));
			}
		}
	}

	/** A group found through one of its members says which one. */
	private static Item groupItem(CatalogEntry entry, boolean isUnlocked, String footer, String query)
	{
		if (!CatalogSearch.contains(entry.getName(), query))
		{
			footer = entry.getMembers().stream()
				.filter(member -> CatalogSearch.contains(member.getName(), query))
				.map(member -> "Has " + member.getName())
				.findFirst().orElse(footer);
		}
		return new Item(entry.getPicturePageIds(), entry.getName(), isUnlocked, footer, entry);
	}

	private void collectMembers()
	{
		String normalized = query.trim().toLowerCase(Locale.ROOT);
		boolean isUnlocked = isUnlocked(group, unlocked);
		List<CatalogEntry.Member> members = new ArrayList<>(group.getMembers());
		if (!normalized.isEmpty())
		{
			// Whoever was searched for comes first.
			members.sort(Comparator.comparing(member -> !CatalogSearch.contains(member.getName(), normalized)));
		}
		for (CatalogEntry.Member member : members)
		{
			items.add(new Item(Collections.singletonList(member.getPageId()), member.getName(), isUnlocked,
				isUnlocked ? "Resurrected" : "Locked", null));
		}
	}

	private void openGroup(CatalogEntry selected)
	{
		listPage = page;
		group = selected;
		resetPage();
	}

	private void leaveGroup()
	{
		group = null;
		items = null;
		page = listPage;
	}

	private static boolean isUnlocked(CatalogEntry entry, Set<Long> unlockedPages)
	{
		for (Long pageId : entry.getPageIds())
		{
			if (unlockedPages.contains(pageId))
			{
				return true;
			}
		}
		return false;
	}

	private void resetPage()
	{
		page = 0;
		items = null;
	}

	private void setQuery(String query)
	{
		this.query = query;
		resetPage();
	}

	private void press(Control control)
	{
		searching = control == Control.SEARCH || control == Control.CLEAR_SEARCH;
		switch (control)
		{
			case SEARCH:
				break;
			case CLEAR_SEARCH:
				setQuery("");
				break;
			case BACK:
				leaveGroup();
				break;
			case CLOSE:
				setOpen(false);
				break;
			case FREE_ONLY:
				freeOnly = !freeOnly;
				resetPage();
				break;
			case FIRST:
				page = 0;
				break;
			case PREVIOUS:
				page = Math.max(0, page - 1);
				break;
			case NEXT:
				page = Math.min(pageCount - 1, page + 1);
				break;
			case LAST:
				page = pageCount - 1;
				break;
			default:
				tab = Tab.valueOf(control.name());
				resetPage();
		}
	}

	private boolean isOver(Point point)
	{
		return open && window != null && window.contains(point);
	}

	@Override
	public synchronized MouseEvent mousePressed(MouseEvent event)
	{
		pressConsumed = !event.isConsumed() && isOver(event.getPoint());
		if (!pressConsumed)
		{
			searching = false;
		}
		else
		{
			if (event.getButton() == MouseEvent.BUTTON1)
			{
				Control pressed = null;
				for (Map.Entry<Control, Rectangle> control : controls.entrySet())
				{
					// The clear button sits inside the search field, so the later hit wins.
					if (control.getValue().contains(event.getPoint()))
					{
						pressed = control.getKey();
					}
				}
				if (pressed == null)
				{
					searching = false;
					groupCards.entrySet().stream()
						.filter(card -> card.getKey().contains(event.getPoint()))
						.map(Map.Entry::getValue)
						.findFirst()
						.ifPresent(selected ->
						{
							openGroup(selected);
							// The cards are gone until the next frame is drawn.
							groupCards.clear();
						});
				}
				else
				{
					press(pressed);
				}
			}
			event.consume();
		}
		return event;
	}

	@Override
	public synchronized MouseEvent mouseReleased(MouseEvent event)
	{
		if (pressConsumed)
		{
			event.consume();
		}
		return event;
	}

	@Override
	public synchronized MouseEvent mouseClicked(MouseEvent event)
	{
		if (pressConsumed)
		{
			event.consume();
		}
		return event;
	}

	@Override
	public synchronized MouseEvent mouseMoved(MouseEvent event)
	{
		hover = event.getPoint();
		return event;
	}

	@Override
	public MouseEvent mouseDragged(MouseEvent event)
	{
		return event;
	}

	@Override
	public MouseEvent mouseEntered(MouseEvent event)
	{
		return event;
	}

	@Override
	public MouseEvent mouseExited(MouseEvent event)
	{
		return event;
	}

	@Override
	public synchronized MouseWheelEvent mouseWheelMoved(MouseWheelEvent event)
	{
		if (isOver(event.getPoint()))
		{
			press(event.getWheelRotation() > 0 ? Control.NEXT : Control.PREVIOUS);
			event.consume();
		}
		return event;
	}

	@Override
	public synchronized void keyPressed(KeyEvent event)
	{
		if (!open || event.isConsumed() && !searching)
		{
			return;
		}
		int key = event.getKeyCode();
		if (searching)
		{
			// Keep typed keys away from the game and its hotkeys.
			if (key == KeyEvent.VK_ESCAPE || key == KeyEvent.VK_ENTER)
			{
				searching = false;
			}
			event.consume();
		}
		else if (key == KeyEvent.VK_ESCAPE)
		{
			if (group != null)
			{
				leaveGroup();
			}
			else
			{
				setOpen(false);
			}
			event.consume();
		}
	}

	@Override
	public synchronized void keyTyped(KeyEvent event)
	{
		if (!open || !searching)
		{
			return;
		}
		char typed = event.getKeyChar();
		if (typed == '\b')
		{
			if (!query.isEmpty())
			{
				setQuery(query.substring(0, query.length() - 1));
			}
		}
		else if (typed != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(typed) && query.length() < MAX_QUERY)
		{
			setQuery(query + typed);
		}
		event.consume();
	}

	@Override
	public void keyReleased(KeyEvent event)
	{
	}

	private static int clamp(int value, int minimum, int maximum)
	{
		return Math.max(minimum, Math.min(maximum, value));
	}

	private static final class Item
	{
		private final List<Long> pictures;
		private final String name;
		private final boolean unlocked;
		private final String footer;
		// Set when clicking the card lists the group's members.
		private final CatalogEntry group;

		private Item(List<Long> pictures, String name, boolean unlocked, String footer, CatalogEntry group)
		{
			this.pictures = pictures;
			this.name = name;
			this.unlocked = unlocked;
			this.footer = footer;
			this.group = group;
		}
	}
}
