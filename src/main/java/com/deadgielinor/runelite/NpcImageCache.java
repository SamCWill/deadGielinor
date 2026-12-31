package com.deadgielinor.runelite;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import net.runelite.client.util.Filepath;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lazily loads NPC pictures from the OSRS Wiki, keyed by wiki page ID. Pictures, and the fact that a page
 * has no usable picture, are kept on disk so the wiki is only asked once. Failed requests are retried after
 * a delay. All methods are safe to call from the render thread.
 */
class NpcImageCache
{
	private static final Logger LOG = LoggerFactory.getLogger(NpcImageCache.class);
	private static final HttpUrl WIKI_API = HttpUrl.get("https://oldschool.runescape.wiki/api.php");
	private static final HttpUrl WIKI_FILE = HttpUrl.get("https://oldschool.runescape.wiki/w/Special:FilePath");
	private static final Pattern INFOBOX_IMAGE =
		Pattern.compile("\\|\\s*(?:bucket)?image\\d*\\s*=\\s*\\[\\[File:([^|\\]\\n]+)", Pattern.CASE_INSENSITIVE);
	private static final Pattern CACHED_FILE = Pattern.compile("(\\d{1,18})\\.png");
	private static final String USER_AGENT = "DeadGielinor RuneLite plugin";
	private static final int THUMBNAIL_WIDTH = 240;
	private static final int MAX_SIDE = 240;
	private static final int MEMORY_LIMIT = 100;
	private static final int BATCH_SIZE = 50;
	private static final long MAX_BYTES = 4 * 1024 * 1024;
	private static final long RETRY_NANOS = 300_000_000_000L;

	static final class Picture
	{
		private final BufferedImage image;
		private final BufferedImage silhouette;

		private Picture(BufferedImage image)
		{
			this.image = image;
			this.silhouette = silhouette(image);
		}

		BufferedImage getImage()
		{
			return image;
		}

		BufferedImage getSilhouette()
		{
			return silhouette;
		}
	}

	private final OkHttpClient http;
	private final Gson gson;
	private final Filepath directory;
	private final BooleanSupplier downloadsEnabled;
	private final ExecutorService disk = executor(1, "dead-gielinor-image-disk");
	private final ExecutorService lookups = executor(1, "dead-gielinor-image-lookup");
	private final ExecutorService downloads = executor(3, "dead-gielinor-image");
	private final Map<Long, Picture> pictures = new LinkedHashMap<Long, Picture>(16, 0.75f, true)
	{
		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, Picture> eldest)
		{
			return size() > MEMORY_LIMIT;
		}
	};
	private final Set<Long> unavailable = new HashSet<>();
	// Pages that are loading, or waiting until the stored nanoTime to retry a failed request.
	private final Map<Long, Long> blocked = new HashMap<>();
	private static final long LOADING = Long.MAX_VALUE;

	NpcImageCache(OkHttpClient http, Gson gson, Filepath directory, BooleanSupplier downloadsEnabled)
	{
		this.http = http;
		this.gson = gson;
		this.directory = directory;
		this.downloadsEnabled = downloadsEnabled;
	}

	/** The page to draw or load for an unlock: the first that has a picture or may still get one. */
	static long representative(NpcImageCache images, List<Long> pageIds)
	{
		for (long pageId : pageIds)
		{
			if (images.get(pageId) != null || !images.isSettled(pageId))
			{
				return pageId;
			}
		}
		return pageIds.get(0);
	}

	/** Returns the picture if it is already in memory, without starting a load. */
	synchronized Picture get(long pageId)
	{
		return pictures.get(pageId);
	}

	/** True once the page has a picture, or is known not to have one for now. */
	synchronized boolean isSettled(long pageId)
	{
		Long until = blocked.get(pageId);
		return pictures.containsKey(pageId) || unavailable.contains(pageId) || until != null && until != LOADING;
	}

	/** Pages whose picture can be shown without asking the wiki. */
	Set<Long> cachedPageIds()
	{
		Set<Long> cached = new HashSet<>();
		synchronized (this)
		{
			cached.addAll(pictures.keySet());
		}
		try (Stream<Filepath> files = directory.walk(1))
		{
			files.forEach(path ->
			{
				Matcher file = CACHED_FILE.matcher(path.getFileName());
				if (file.matches())
				{
					cached.add(Long.parseLong(file.group(1)));
				}
			});
		}
		catch (NoSuchFileException ex)
		{
			// Nothing has been cached yet.
		}
		catch (IOException ex)
		{
			LOG.debug("Unable to list cached NPC pictures", ex);
		}
		return cached;
	}

	void request(Collection<Long> pageIds)
	{
		List<Long> wanted = new ArrayList<>();
		synchronized (this)
		{
			long now = System.nanoTime();
			for (Long pageId : pageIds)
			{
				Long until = blocked.get(pageId);
				if (!pictures.containsKey(pageId) && !unavailable.contains(pageId)
					&& (until == null || until != LOADING && now - until >= 0))
				{
					blocked.put(pageId, LOADING);
					wanted.add(pageId);
				}
			}
		}
		if (!wanted.isEmpty())
		{
			submit(disk, () -> load(wanted));
		}
	}

	void shutDown()
	{
		disk.shutdownNow();
		lookups.shutdownNow();
		downloads.shutdownNow();
	}

	synchronized void downloadsSettingChanged()
	{
		blocked.entrySet().removeIf(entry -> entry.getValue() != LOADING);
	}

	private void load(List<Long> pageIds)
	{
		List<Long> missing = new ArrayList<>();
		for (Long pageId : pageIds)
		{
			BufferedImage stored = read(file(pageId));
			if (stored != null)
			{
				store(pageId, stored);
			}
			else if (marker(pageId).exists())
			{
				remember(pageId);
			}
			else
			{
				missing.add(pageId);
			}
		}
		if (!missing.isEmpty())
		{
			// A separate thread, so a slow wiki request never delays cached pictures.
			submit(lookups, () -> download(missing));
		}
	}

	private void download(List<Long> missing)
	{
		if (!downloadsEnabled.getAsBoolean())
		{
			missing.forEach(this::deferDisabled);
			return;
		}
		for (int start = 0; start < missing.size(); start += BATCH_SIZE)
		{
			List<Long> batch = missing.subList(start, Math.min(start + BATCH_SIZE, missing.size()));
			try
			{
				Map<Long, String> urls = lookUp(batch);
				for (Long pageId : batch)
				{
					String url = urls.get(pageId);
					if (url == null)
					{
						if (!isSettled(pageId))
						{
							fail(pageId);
						}
					}
					else
					{
						submit(downloads, () -> download(pageId, url));
					}
				}
			}
			catch (IOException | RuntimeException ex)
			{
				LOG.debug("Unable to look up NPC pictures", ex);
				batch.forEach(this::fail);
			}
		}
	}

	private Map<Long, String> lookUp(List<Long> pageIds) throws IOException
	{
		Map<Long, String> urls = new HashMap<>();
		List<Long> without = new ArrayList<>();
		Map<Long, String> animations = new HashMap<>();
		for (JsonObject page : query(pageIds, "prop", "pageimages", "piprop", "thumbnail",
			"pithumbsize", Integer.toString(THUMBNAIL_WIDTH), "pilimit", Integer.toString(BATCH_SIZE)))
		{
			long pageId = page.get("pageid").getAsLong();
			String source = page.has("thumbnail")
				? page.getAsJsonObject("thumbnail").get("source").getAsString() : null;
			// Java cannot decode WebP, but the infobox may also name a picture in another format.
			// A GIF is often a scene from the article, of which only one frame would be shown.
			String lower = source == null ? "" : source.toLowerCase(Locale.ROOT);
			if (source != null && !lower.contains(".webp") && !lower.contains(".gif"))
			{
				urls.put(pageId, source);
			}
			else
			{
				without.add(pageId);
				if (lower.contains(".gif"))
				{
					animations.put(pageId, source);
				}
			}
		}
		if (!without.isEmpty())
		{
			// Pages with several variants often have no page image, but their infobox names one.
			for (JsonObject page : query(without, "prop", "revisions", "rvprop", "content", "rvslots", "main"))
			{
				if (page.has("missing"))
				{
					markUnavailable(page.get("pageid").getAsLong());
				}
				long pageId = page.get("pageid").getAsLong();
				if (!page.has("revisions"))
				{
					continue;
				}
				Matcher file = INFOBOX_IMAGE.matcher(page.getAsJsonArray("revisions").get(0).getAsJsonObject()
					.getAsJsonObject("slots").getAsJsonObject("main").get("content").getAsString());
				String name = null;
				while (name == null && file.find())
				{
					String candidate = file.group(1).trim().toLowerCase(Locale.ROOT);
					if (!candidate.endsWith(".webp") && !(candidate.endsWith(".gif") && animations.containsKey(pageId)))
					{
						name = file.group(1).trim();
					}
				}
				if (name != null)
				{
					urls.put(pageId, WIKI_FILE.newBuilder()
						.addPathSegment(name)
						.addQueryParameter("width", Integer.toString(THUMBNAIL_WIDTH))
						.toString());
				}
				else if (animations.containsKey(pageId))
				{
					urls.put(pageId, animations.get(pageId));
				}
				else
				{
					markUnavailable(pageId);
				}
			}
		}
		return urls;
	}

	private List<JsonObject> query(List<Long> pageIds, String... parameters) throws IOException
	{
		HttpUrl.Builder url = WIKI_API.newBuilder()
			.addQueryParameter("action", "query")
			.addQueryParameter("format", "json")
			.addQueryParameter("formatversion", "2")
			.addQueryParameter("pageids", pageIds.stream().map(String::valueOf).collect(Collectors.joining("|")));
		for (int i = 0; i < parameters.length; i += 2)
		{
			url.addQueryParameter(parameters[i], parameters[i + 1]);
		}
		JsonObject root = gson.fromJson(new String(fetch(url.build()), StandardCharsets.UTF_8), JsonObject.class);
		List<JsonObject> pages = new ArrayList<>();
		for (JsonElement element : root.getAsJsonObject("query").getAsJsonArray("pages"))
		{
			JsonObject page = element.getAsJsonObject();
			if (page.has("pageid"))
			{
				pages.add(page);
			}
		}
		return pages;
	}

	private void download(long pageId, String url)
	{
		try
		{
			byte[] bytes = fetch(HttpUrl.get(url));
			BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
			if (image != null)
			{
				BufferedImage scaled = scale(image);
				write(file(pageId), scaled);
				store(pageId, scaled);
			}
			else if (isWebp(bytes))
			{
				// Java cannot decode WebP, so downloading it again would not help.
				markUnavailable(pageId);
			}
			else
			{
				fail(pageId);
			}
		}
		catch (FileNotFoundException ex)
		{
			markUnavailable(pageId);
		}
		catch (IOException | RuntimeException ex)
		{
			LOG.debug("Unable to download NPC picture for page {}", pageId, ex);
			fail(pageId);
		}
	}

	private byte[] fetch(HttpUrl url) throws IOException
	{
		Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).build();
		LOG.debug("Querying the wiki: {}", url);
		try (Response response = http.newCall(request).execute())
		{
			ResponseBody body = response.body();
			if (response.code() == 404)
			{
				throw new FileNotFoundException(url.toString());
			}
			if (!response.isSuccessful() || body == null || body.source().request(MAX_BYTES + 1))
			{
				throw new IOException("Unexpected response " + response.code() + " from " + url.host());
			}
			return body.bytes();
		}
	}

	private Filepath file(long pageId)
	{
		return directory.joinSegment(pageId + ".png");
	}

	private Filepath marker(long pageId)
	{
		return directory.joinSegment(pageId + ".nopicture");
	}

	private synchronized void remember(long pageId)
	{
		unavailable.add(pageId);
		blocked.remove(pageId);
	}

	private void markUnavailable(long pageId)
	{
		try
		{
			directory.createDirectories();
			marker(pageId).write(new byte[0]);
		}
		catch (IOException ex)
		{
			LOG.debug("Unable to remember that page {} has no picture", pageId, ex);
		}
		remember(pageId);
	}

	private static boolean isWebp(byte[] bytes)
	{
		return bytes.length > 12 && new String(bytes, 8, 4, StandardCharsets.US_ASCII).equals("WEBP");
	}

	private static BufferedImage read(Filepath file)
	{
		if (!file.isFile())
		{
			return null;
		}
		try (InputStream input = file.openInputStream())
		{
			return ImageIO.read(input);
		}
		catch (IOException ex)
		{
			return null;
		}
	}

	private void write(Filepath file, BufferedImage image)
	{
		try
		{
			directory.createDirectories();
			Filepath temporary = directory.createTempFile("image", ".tmp");
			try (OutputStream output = temporary.openOutputStream())
			{
				ImageIO.write(image, "png", output);
			}
			temporary.moveTo(file, StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException ex)
		{
			LOG.debug("Unable to cache NPC picture {}", file, ex);
		}
	}

	private void store(long pageId, BufferedImage image)
	{
		Picture picture = new Picture(image);
		synchronized (this)
		{
			pictures.put(pageId, picture);
			blocked.remove(pageId);
		}
	}

	private synchronized void fail(long pageId)
	{
		blocked.put(pageId, System.nanoTime() + RETRY_NANOS);
	}

	private synchronized void deferDisabled(long pageId)
	{
		if (downloadsEnabled.getAsBoolean())
		{
			blocked.remove(pageId);
		}
		else
		{
			fail(pageId);
		}
	}

	private static BufferedImage scale(BufferedImage source)
	{
		double ratio = Math.min(1.0, (double) MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
		int width = Math.max(1, (int) Math.round(source.getWidth() * ratio));
		int height = Math.max(1, (int) Math.round(source.getHeight() * ratio));
		BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = result.createGraphics();
		graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		graphics.drawImage(source, 0, 0, width, height, null);
		graphics.dispose();
		return result;
	}

	static BufferedImage silhouette(BufferedImage source)
	{
		int width = source.getWidth();
		int height = source.getHeight();
		int[] pixels = source.getRGB(0, 0, width, height, null, 0, width);
		for (int i = 0; i < pixels.length; i++)
		{
			pixels[i] = (pixels[i] & 0xFF000000) | 0x0A0A0C;
		}
		BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		result.setRGB(0, 0, width, height, pixels, 0, width);
		return result;
	}

	private static void submit(ExecutorService executor, Runnable task)
	{
		try
		{
			executor.execute(task);
		}
		catch (RejectedExecutionException ex)
		{
			LOG.debug("Image cache is shut down", ex);
		}
	}

	private static ExecutorService executor(int threads, String name)
	{
		return Executors.newFixedThreadPool(threads, task ->
		{
			Thread thread = new Thread(task, name);
			thread.setDaemon(true);
			return thread;
		});
	}
}
