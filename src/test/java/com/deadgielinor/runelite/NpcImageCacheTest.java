package com.deadgielinor.runelite;

import com.google.gson.Gson;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import net.runelite.client.util.Filepath;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class NpcImageCacheTest
{
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void disabledDownloadsMakeNoRequestsAndEnablingRetriesImmediately() throws Exception
	{
		AtomicBoolean enabled = new AtomicBoolean(false);
		List<String> requests = new CopyOnWriteArrayList<>();
		BufferedImage source = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		ImageIO.write(source, "png", png);
		OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
		{
			String url = chain.request().url().toString();
			requests.add(url);
			byte[] body = url.contains("prop=pageimages")
				? ("{\"query\":{\"pages\":[{\"pageid\":1,\"thumbnail\":{\"source\":"
					+ "\"https://oldschool.runescape.wiki/images/a.png\"}}]}}").getBytes("UTF-8")
				: png.toByteArray();
			return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
				.message("OK").body(ResponseBody.create(MediaType.parse("application/octet-stream"), body)).build();
		}).build();
		NpcImageCache cache = new NpcImageCache(http, new Gson(),
			Filepath.Unchecked.getRooted(temp.getRoot().toPath()), enabled::get);
		try
		{
			cache.request(Arrays.asList(1L));
			await(cache, 1);
			assertTrue(requests.isEmpty());
			enabled.set(true);
			cache.downloadsSettingChanged();
			cache.request(Arrays.asList(1L));
			await(cache, 1);
			assertNotNull(cache.get(1));
			assertEquals(2, requests.size());
		}
		finally
		{
			cache.shutDown();
		}
	}

	@Test
	public void downloadsEachPictureOnceAndMakesASilhouette() throws Exception
	{
		BufferedImage source = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
		source.setRGB(0, 0, 0xFFFF0000);
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		ImageIO.write(source, "png", png);
		List<String> requests = new CopyOnWriteArrayList<>();
		OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
		{
			String url = chain.request().url().toString();
			requests.add(url);
			byte[] body;
			if (url.contains("prop=pageimages"))
			{
				body = ("{\"query\":{\"pages\":[{\"pageid\":1,\"thumbnail\":{\"source\":"
					+ "\"https://oldschool.runescape.wiki/images/a.png\"}},{\"pageid\":2,\"thumbnail\":{\"source\":"
					+ "\"https://oldschool.runescape.wiki/images/thumb/b.webp/240px-b.webp?c1\"}},{\"pageid\":3},{\"pageid\":4,\"thumbnail\":{\"source\":"
					+ "\"https://oldschool.runescape.wiki/images/Pyre.gif?7\"}}]}}")
					.getBytes("UTF-8");
			}
			else if (url.contains("prop=revisions"))
			{
				body = ("{\"query\":{\"pages\":[{\"pageid\":2,\"revisions\":[{\"slots\":{\"main\":{\"content\":"
					+ "\"|image1 = [[File:Lizard.webp|280px]]\\n|bucketimage = [[File:Lizard (green).png]]\"}}}]},"
					+ "{\"pageid\":3,\"revisions\":[{\"slots\":{\"main\":{\"content\":\"No infobox\"}}}]},"
					+ "{\"pageid\":4,\"revisions\":[{\"slots\":{\"main\":{\"content\":"
					+ "\"|image = [[File:Spirit.png|200px]]\"}}}]}]}}")
					.getBytes("UTF-8");
			}
			else
			{
				body = png.toByteArray();
			}
			return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
				.message("OK").body(ResponseBody.create(MediaType.parse("application/octet-stream"), body)).build();
		}).build();

		NpcImageCache cache = new NpcImageCache(http, new Gson(), Filepath.Unchecked.getRooted(temp.getRoot().toPath()), () -> true);
		cache.request(Arrays.asList(1L, 2L, 3L, 4L));
		cache.request(Arrays.asList(1L, 2L, 3L, 4L));
		await(cache, 1);
		await(cache, 2);
		await(cache, 3);
		await(cache, 4);
		assertNotNull(cache.get(2));
		assertNull(cache.get(3));
		// Two lookups and three downloads.
		assertEquals(5, requests.size());
		assertTrue(requests.stream().anyMatch(url -> url.contains("Special:FilePath/Spirit.png")));
		assertTrue(requests.stream().anyMatch(url -> url.contains("Special:FilePath/Lizard%20(green).png")));
		NpcImageCache.Picture picture = cache.get(1);
		assertEquals(0xFF0A0A0C, picture.getSilhouette().getRGB(0, 0));
		assertEquals(0, picture.getSilhouette().getRGB(1, 0) >>> 24);
		cache.shutDown();

		// After a restart neither the pictures nor the missing one are asked for again.
		NpcImageCache restarted = new NpcImageCache(http, new Gson(),
			Filepath.Unchecked.getRooted(temp.getRoot().toPath()), () -> true);
		assertEquals(new java.util.HashSet<>(Arrays.asList(1L, 2L, 4L)), restarted.cachedPageIds());
		restarted.request(Arrays.asList(1L, 2L, 3L));
		await(restarted, 1);
		await(restarted, 2);
		await(restarted, 3);
		assertNotNull(restarted.get(1));
		assertNotNull(restarted.get(2));
		assertEquals(5, requests.size());
		restarted.shutDown();
	}

	private static void await(NpcImageCache cache, long pageId) throws IOException, InterruptedException
	{
		for (int i = 0; i < 500 && !cache.isSettled(pageId); i++)
		{
			Thread.sleep(10);
		}
		assertTrue(cache.isSettled(pageId));
	}
}
