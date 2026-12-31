package com.deadgielinor.runelite;

import com.deadgielinor.catalog.CatalogEntry;
import com.deadgielinor.reveal.RevealSequence;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;
import net.runelite.api.Client;
import net.runelite.client.input.KeyListener;
import net.runelite.client.input.MouseListener;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/**
 * Summoning circle in the middle of the screen: silhouettes flicker above it, then the resurrected NPC rises
 * out of the ground and stays until the player clicks.
 */
class RevealOverlay extends Overlay implements MouseListener, KeyListener
{
	private static final long SPIN_MILLIS = 4000;
	private static final long RISE_MILLIS = 800;
	// Longest wait for pictures before the spin starts with those that have arrived.
	private static final long LOAD_MILLIS = 2000;
	private static final int DECOYS = 5;
	private static final int PLENTY_CACHED = 20;
	private static final int FIGURE_WIDTH = 220;
	private static final int FIGURE_HEIGHT = 180;
	private static final int MEMBER_LINES = 4;
	private static final Color SPIRIT = new Color(90, 230, 150);
	private static final Color BONE = new Color(238, 232, 212);

	private final Client client;
	private final NpcImageCache images;
	private final LongSupplier nanoTime;
	private volatile Reveal reveal;
	private volatile boolean visible;
	private boolean pressConsumed;

	RevealOverlay(Client client, NpcImageCache images)
	{
		this(client, images, System::nanoTime);
	}

	RevealOverlay(Client client, NpcImageCache images, LongSupplier nanoTime)
	{
		this.client = client;
		this.images = images;
		this.nanoTime = nanoTime;
		setPosition(OverlayPosition.DYNAMIC);
		setLayer(OverlayLayer.ALWAYS_ON_TOP);
		setPriority(Overlay.PRIORITY_HIGHEST);
	}

	/** Spins through the winner and a few decoys taken from the front of the shuffled pool. */
	void start(List<CatalogEntry> pool, CatalogEntry winner)
	{
		Set<Long> cached = images.cachedPageIds();
		List<CatalogEntry> figures = decoys(pool, winner, cached);
		figures.add(winner);
		Collections.shuffle(figures);
		// A group is shown as whichever of its members already has a cached picture.
		List<Long> pageIds = new ArrayList<>();
		figures.forEach(entry -> pageIds.add(entry.getPicturePageIds().stream()
			.filter(cached::contains).findFirst().orElse(entry.getPageId())));
		Set<Long> wanted = new LinkedHashSet<>(pageIds);
		// The catalog lists every member of the winner, so fetch their pictures too without waiting for them.
		wanted.addAll(winner.getPicturePageIds());
		images.request(new ArrayList<>(wanted));
		reveal = new Reveal(new RevealSequence<>(figures, winner), pageIds, nanoTime.getAsLong());
	}

	/**
	 * With plenty of pictures cached, every decoy comes from the cache. Otherwise the cached ones are used
	 * first and the rest are downloaded.
	 */
	private List<CatalogEntry> decoys(List<CatalogEntry> pool, CatalogEntry winner, Set<Long> cached)
	{
		List<CatalogEntry> ready = new ArrayList<>();
		List<CatalogEntry> others = new ArrayList<>();
		for (CatalogEntry entry : pool)
		{
			if (entry.getPageId() != winner.getPageId())
			{
				(entry.getPicturePageIds().stream().anyMatch(cached::contains) ? ready : others).add(entry);
			}
		}
		if (ready.size() < PLENTY_CACHED)
		{
			ready.addAll(others);
		}
		else
		{
			Collections.shuffle(ready);
		}
		return new ArrayList<>(ready.subList(0, Math.min(DECOYS, ready.size())));
	}

	void clear()
	{
		reveal = null;
		visible = false;
	}

	/** True once the winner has been shown, or when no reveal is running. */
	boolean isRevealed()
	{
		Reveal current = reveal;
		return current == null || elapsed(current) >= SPIN_MILLIS;
	}

	private boolean isDismissable()
	{
		Reveal current = reveal;
		// The short wait stops a stray click from skipping the NPC as it appears.
		return visible && current != null && elapsed(current) >= SPIN_MILLIS + RISE_MILLIS;
	}

	private long elapsed(Reveal current)
	{
		long now = nanoTime.getAsLong();
		synchronized (current)
		{
			if (!current.spinning)
			{
				if ((now - current.created) / 1_000_000 < LOAD_MILLIS
					&& !current.pageIds.stream().allMatch(images::isSettled))
				{
					return 0;
				}
				current.spinning = true;
				current.spinStarted = now;
			}
			return (now - current.spinStarted) / 1_000_000;
		}
	}

	@Override
	public Dimension render(Graphics2D graphics)
	{
		Reveal current = reveal;
		if (current == null)
		{
			visible = false;
			return null;
		}
		long elapsed = elapsed(current);
		boolean complete = current.sequence.isComplete(elapsed);
		CatalogEntry frame = current.sequence.frameAt(elapsed, entry -> picture(entry) != null);
		int width = client.getCanvasWidth();
		int height = client.getCanvasHeight();
		int x = width / 2;
		int ground = height / 2 + 70;
		long time = nanoTime.getAsLong() / 1_000_000;

		Graphics2D g = (Graphics2D) graphics.create();
		try
		{
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.setPaint(new RadialGradientPaint(new Point2D.Float(x, height / 2f), Math.max(1, Math.max(width, height) * 0.6f),
				new float[]{0f, 1f}, new Color[]{new Color(4, 14, 10, 215), new Color(0, 0, 0, 120)}));
			g.fillRect(0, 0, width, height);

			glow(g, x, ground - FIGURE_HEIGHT / 2, 150, 130, complete ? 170 : 120 + (int) (40 * Math.sin(time / 90.0)));
			circle(g, x, ground, time);
			double risen = complete ? Math.min(1.0, (elapsed - SPIN_MILLIS) / (double) RISE_MILLIS) : 1.0;
			figure(g, x, ground, picture(frame), complete, risen, time);
			wisps(g, x, ground, time);

			g.setFont(FontManager.getRunescapeBoldFont());
			if (complete)
			{
				title(g, x, ground, frame, height);
			}
			else
			{
				CardPainter.centered(g, "Something stirs beneath Gielinor...",
					new Rectangle(x - 200, ground + 44, 400, 20), SPIRIT);
			}
		}
		finally
		{
			g.dispose();
		}
		visible = true;
		return null;
	}

	private NpcImageCache.Picture picture(CatalogEntry entry)
	{
		for (long pageId : entry.getPicturePageIds())
		{
			NpcImageCache.Picture picture = images.get(pageId);
			if (picture != null)
			{
				return picture;
			}
		}
		return null;
	}

	private static void glow(Graphics2D g, int x, int y, int radiusX, int radiusY, int alpha)
	{
		Graphics2D halo = (Graphics2D) g.create();
		halo.translate(x, y);
		halo.scale(1.0, (double) radiusY / radiusX);
		halo.setPaint(new RadialGradientPaint(new Point2D.Float(), radiusX, new float[]{0f, 0.55f, 1f},
			new Color[]{spirit(alpha), spirit(alpha / 2), spirit(0)}));
		halo.fillOval(-radiusX, -radiusX, radiusX * 2, radiusX * 2);
		halo.dispose();
	}

	private static Color spirit(int alpha)
	{
		return new Color(SPIRIT.getRed(), SPIRIT.getGreen(), SPIRIT.getBlue(), alpha);
	}

	private static void circle(Graphics2D g, int x, int ground, long time)
	{
		g.setColor(spirit(60));
		g.fillOval(x - 130, ground - 30, 260, 60);
		g.setStroke(new BasicStroke(2.5f));
		g.setColor(SPIRIT);
		g.drawOval(x - 130, ground - 30, 260, 60);
		g.setStroke(new BasicStroke(1f));
		g.drawOval(x - 100, ground - 22, 200, 44);
		// Runes orbiting between the two rings.
		for (int rune = 0; rune < 12; rune++)
		{
			double angle = rune * Math.PI / 6 + time / 900.0;
			int runeX = x + (int) (115 * Math.cos(angle));
			int runeY = ground + (int) (26 * Math.sin(angle));
			g.fillPolygon(new int[]{runeX, runeX + 4, runeX, runeX - 4}, new int[]{runeY - 5, runeY, runeY + 5, runeY}, 4);
		}
	}

	private static void wisps(Graphics2D g, int x, int ground, long time)
	{
		for (int wisp = 0; wisp < 16; wisp++)
		{
			double phase = (time / 1600.0 + wisp * 0.381) % 1.0;
			int wispX = x + (int) (Math.sin(wisp * 2.4) * 120 + Math.sin(time / 300.0 + wisp) * 7);
			int wispY = ground + (int) (Math.cos(wisp * 1.7) * 18 - phase * 150);
			int size = 3 + wisp % 3;
			g.setColor(spirit((int) (220 * (1 - phase))));
			g.fillOval(wispX, wispY, size, size);
		}
	}

	/** Draws the NPC standing on the circle; while rising, the part below the ground is hidden. */
	private static void figure(Graphics2D g, int x, int ground, NpcImageCache.Picture picture, boolean complete,
		double risen, long time)
	{
		Graphics2D clipped = (Graphics2D) g.create();
		clipped.clipRect(x - FIGURE_WIDTH, ground - FIGURE_HEIGHT - 20, FIGURE_WIDTH * 2, FIGURE_HEIGHT + 30);
		int bottom = ground + 8 + (int) ((1 - risen) * FIGURE_HEIGHT);
		if (picture == null)
		{
			CardPainter.placeholder(clipped, new Rectangle(x - 70, bottom - 150, 140, 140));
		}
		else
		{
			BufferedImage image = complete ? picture.getImage() : picture.getSilhouette();
			double ratio = Math.min((double) FIGURE_WIDTH / image.getWidth(),
				(double) FIGURE_HEIGHT / image.getHeight());
			int width = Math.max(1, (int) (image.getWidth() * ratio));
			int height = Math.max(1, (int) (image.getHeight() * ratio));
			int bob = complete ? 0 : (int) (4 * Math.sin(time / 160.0)) - 8;
			clipped.drawImage(image, x - width / 2, bottom - height + bob, width, height, null);
		}
		clipped.dispose();
	}

	private static void title(Graphics2D g, int x, int ground, CatalogEntry entry, int canvasHeight)
	{
		Font font = FontManager.getRunescapeBoldFont().deriveFont(32f);
		g.setFont(font);
		int y = ground + 34;
		for (String line : CardPainter.wrap(g.getFontMetrics(), entry.getName(), 440))
		{
			CardPainter.centered(g, line, new Rectangle(x - 230, y, 460, 34), BONE);
			y += 32;
		}
		g.setFont(FontManager.getRunescapeBoldFont());
		int members = entry.getMembers().size();
		String news = members == 0
			? "An NPC has returned to Gielinor"
			: members + " NPCs have returned to Gielinor";
		CardPainter.centered(g, news, new Rectangle(x - 200, y + 4, 400, 20), SPIRIT);
		y += 26;
		g.setFont(FontManager.getRunescapeSmallFont());
		if (members > 0)
		{
			// Leave room for the closing hint below the names.
			int room = Math.max(1, Math.min(MEMBER_LINES, (canvasHeight - y - 20) / 14));
			List<String> names = new ArrayList<>();
			entry.getMembers().forEach(member -> names.add(member.getName()));
			for (String line : memberLines(g.getFontMetrics(), names, 480, room))
			{
				CardPainter.centered(g, line, new Rectangle(x - 250, y, 500, 14), BONE);
				y += 14;
			}
		}
		CardPainter.centered(g, "Click to continue", new Rectangle(x - 200, y + 2, 400, 18), Color.LIGHT_GRAY);
	}

	/** Lists names over at most the given number of lines, counting any that do not fit. */
	static List<String> memberLines(FontMetrics metrics, List<String> names, int width, int maximum)
	{
		List<String> lines = new ArrayList<>();
		String line = "";
		for (int i = 0; i < names.size(); i++)
		{
			String added = line.isEmpty() ? names.get(i) : line + ", " + names.get(i);
			int remaining = names.size() - i - 1;
			// The last line also has to hold the count of names left out.
			String needed = lines.size() == maximum - 1 && remaining > 0 ? added + more(remaining) : added;
			if (metrics.stringWidth(needed) <= width || line.isEmpty())
			{
				line = added;
			}
			else if (lines.size() < maximum - 1)
			{
				lines.add(line + ",");
				line = names.get(i);
			}
			else
			{
				lines.add(line + more(names.size() - i));
				return lines;
			}
		}
		lines.add(line);
		return lines;
	}

	private static String more(int count)
	{
		return " and " + count + " more - see the catalog";
	}

	@Override
	public MouseEvent mousePressed(MouseEvent event)
	{
		// Clicks reach the game during the spin; afterwards the next click anywhere closes the reveal.
		pressConsumed = visible && reveal != null && isRevealed()
			&& event.getButton() != MouseEvent.BUTTON2 && !event.isConsumed();
		if (pressConsumed)
		{
			if (isDismissable())
			{
				clear();
			}
			event.consume();
		}
		return event;
	}

	@Override
	public MouseEvent mouseReleased(MouseEvent event)
	{
		if (pressConsumed)
		{
			event.consume();
		}
		return event;
	}

	@Override
	public MouseEvent mouseClicked(MouseEvent event)
	{
		if (pressConsumed)
		{
			event.consume();
		}
		return event;
	}

	@Override
	public MouseEvent mouseMoved(MouseEvent event)
	{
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
	public void keyPressed(KeyEvent event)
	{
		if (event.getKeyCode() == KeyEvent.VK_ESCAPE && isDismissable())
		{
			clear();
			event.consume();
		}
	}

	@Override
	public void keyTyped(KeyEvent event)
	{
	}

	@Override
	public void keyReleased(KeyEvent event)
	{
	}

	private static final class Reveal
	{
		private final RevealSequence<CatalogEntry> sequence;
		private final List<Long> pageIds;
		private final long created;
		private boolean spinning;
		private long spinStarted;

		private Reveal(RevealSequence<CatalogEntry> sequence, List<Long> pageIds, long created)
		{
			this.sequence = sequence;
			this.pageIds = pageIds;
			this.created = created;
		}
	}
}
