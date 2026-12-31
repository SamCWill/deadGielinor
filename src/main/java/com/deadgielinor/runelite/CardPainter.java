package com.deadgielinor.runelite;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import net.runelite.client.ui.FontManager;

/** Shared drawing for the NPC cards in the catalog window and the reveal. */
final class CardPainter
{
	static final Color BACKGROUND = new Color(22, 22, 24, 245);
	static final Color LOCKED = new Color(110, 110, 114);
	static final Color HIGHLIGHT = new Color(255, 200, 60);

	private CardPainter()
	{
	}

	static void card(Graphics2D graphics, Rectangle bounds, String name, String footer,
		NpcImageCache.Picture picture, boolean revealed, Color accent)
	{
		Graphics2D g = (Graphics2D) graphics.create();
		try
		{
			g.setColor(BACKGROUND);
			g.fillRoundRect(bounds.x, bounds.y, bounds.width, bounds.height, 12, 12);

			int inset = 5;
			int width = bounds.width - inset * 2;
			Rectangle title = new Rectangle(bounds.x + inset, bounds.y + inset, width, 30);
			Rectangle band = new Rectangle(title.x, bounds.y + bounds.height - inset - 18, width, 18);
			Rectangle art = new Rectangle(title.x, title.y + title.height + 3, width,
				band.y - title.y - title.height - 6);
			Color tint = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 55);
			Color artTint = revealed ? tint : new Color(150, 150, 156, 70);
			panel(g, title, tint);
			panel(g, art, artTint);
			panel(g, band, tint);

			g.setFont(FontManager.getRunescapeSmallFont());
			name(g, title, name, revealed ? Color.WHITE : new Color(190, 190, 194));
			centered(g, shortened(g.getFontMetrics(), footer, band.width - 4), band, accent.brighter());

			Rectangle inner = new Rectangle(art.x + 4, art.y + 4, art.width - 8, art.height - 8);
			if (picture == null)
			{
				placeholder(g, inner);
			}
			else
			{
				image(g, inner, revealed ? picture.getImage() : picture.getSilhouette());
			}

			g.setColor(accent);
			g.setStroke(new BasicStroke(revealed ? 2f : 1f));
			g.drawRoundRect(bounds.x, bounds.y, bounds.width - 1, bounds.height - 1, 12, 12);
		}
		finally
		{
			g.dispose();
		}
	}

	static void centered(Graphics2D g, String text, Rectangle bounds, Color color)
	{
		FontMetrics metrics = g.getFontMetrics();
		int x = bounds.x + (bounds.width - metrics.stringWidth(text)) / 2;
		int y = bounds.y + (bounds.height - metrics.getHeight()) / 2 + metrics.getAscent();
		g.setColor(Color.BLACK);
		g.drawString(text, x + 1, y + 1);
		g.setColor(color);
		g.drawString(text, x, y);
	}

	private static void panel(Graphics2D g, Rectangle bounds, Color color)
	{
		g.setColor(color);
		g.fillRoundRect(bounds.x, bounds.y, bounds.width, bounds.height, 8, 8);
	}

	private static void name(Graphics2D g, Rectangle bounds, String name, Color color)
	{
		List<String> lines = wrap(g.getFontMetrics(), name, bounds.width - 6);
		int lineHeight = bounds.height / 2;
		int y = bounds.y + (bounds.height - lines.size() * lineHeight) / 2;
		for (String line : lines)
		{
			centered(g, line, new Rectangle(bounds.x, y, bounds.width, lineHeight), color);
			y += lineHeight;
		}
	}

	/** Splits text into at most two lines, shortening whatever still does not fit. */
	static List<String> wrap(FontMetrics metrics, String text, int width)
	{
		List<String> lines = new ArrayList<>();
		String rest = text;
		if (metrics.stringWidth(rest) > width)
		{
			int split = -1;
			for (int space = rest.indexOf(' '); space > 0; space = rest.indexOf(' ', space + 1))
			{
				if (metrics.stringWidth(rest.substring(0, space)) <= width)
				{
					split = space;
				}
			}
			if (split > 0)
			{
				lines.add(rest.substring(0, split));
				rest = rest.substring(split + 1);
			}
		}
		lines.add(shortened(metrics, rest, width));
		return lines;
	}

	private static String shortened(FontMetrics metrics, String text, int width)
	{
		if (metrics.stringWidth(text) <= width)
		{
			return text;
		}
		String rest = text;
		while (!rest.isEmpty() && metrics.stringWidth(rest + "...") > width)
		{
			rest = rest.substring(0, rest.length() - 1);
		}
		return rest + "...";
	}

	private static void image(Graphics2D g, Rectangle bounds, BufferedImage image)
	{
		double ratio = Math.min((double) bounds.width / image.getWidth(), (double) bounds.height / image.getHeight());
		int width = Math.max(1, (int) (image.getWidth() * ratio));
		int height = Math.max(1, (int) (image.getHeight() * ratio));
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(image, bounds.x + (bounds.width - width) / 2, bounds.y + (bounds.height - height) / 2,
			width, height, null);
	}

	// Generic figure for pictures that are still loading or unavailable.
	static void placeholder(Graphics2D g, Rectangle bounds)
	{
		int unit = Math.min(bounds.width, bounds.height) / 6;
		int x = bounds.x + bounds.width / 2;
		int y = bounds.y + bounds.height / 2;
		g.setColor(new Color(12, 12, 14, 200));
		g.fillOval(x - unit, y - unit * 5 / 2, unit * 2, unit * 2);
		g.fillRoundRect(x - unit * 2, y - unit / 3, unit * 4, unit * 3, unit, unit);
	}
}
