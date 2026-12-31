package com.deadgielinor.progression;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.function.UnaryOperator;
import net.runelite.client.util.Filepath;

public final class ProfileStore
{
	private final Filepath directory;
	private final Map<String, Integer> startingLevels;

	public ProfileStore(Filepath directory, Map<String, Integer> startingLevels)
	{
		this.directory = Objects.requireNonNull(directory, "directory");
		this.startingLevels = new LinkedHashMap<>(startingLevels);
		ProgressState.empty(this.startingLevels);
	}

	public synchronized ProgressState load(long accountHash) throws IOException
	{
		Filepath path = profilePath(accountHash);
		Properties properties = new Properties();
		try (InputStream input = path.openInputStream())
		{
			properties.load(input);
		}
		catch (NoSuchFileException ex)
		{
			return ProgressState.empty(startingLevels);
		}
		try
		{
			if (!"2".equals(properties.getProperty("schema")))
			{
				throw new IllegalArgumentException("Unsupported profile schema");
			}
			Map<String, Integer> levels = new LinkedHashMap<>();
			for (String skill : startingLevels.keySet())
			{
				// A skill released after the profile was saved starts from its starting level.
				levels.put(skill, Integer.parseInt(properties.getProperty("skill." + skill,
					Integer.toString(startingLevels.get(skill)))));
			}
			int count = Integer.parseInt(properties.getProperty("history.count"));
			if (count < 0 || count > 10000)
			{
				throw new IllegalArgumentException("Invalid history length");
			}
			List<UnlockRecord> history = new ArrayList<>();
			for (int i = 0; i < count; i++)
			{
				String prefix = "history." + i + ".";
				long pageId = Long.parseLong(properties.getProperty(prefix + "pageId"));
				String name = properties.getProperty(prefix + "name");
				String[] idStrings = properties.getProperty(prefix + "npcIds").split(",");
				LinkedHashSet<Integer> ids = new LinkedHashSet<>();
				for (String id : idStrings)
				{
					ids.add(Integer.parseInt(id));
				}
				int cost = Integer.parseInt(properties.getProperty(prefix + "cost", "1"));
				history.add(new UnlockRecord(pageId, name, ids, cost));
			}
			// Absent in profiles saved before completion rewards existed.
			Map<RollSource, Integer> completions = new EnumMap<>(RollSource.class);
			for (RollSource source : RollSource.values())
			{
				completions.put(source,
					Integer.parseInt(properties.getProperty("completion." + source.name(), "0")));
			}
			return new ProgressState(startingLevels, levels, history, completions);
		}
		catch (IllegalArgumentException | NullPointerException ex)
		{
			throw new IOException("Invalid profile data in " + path, ex);
		}
	}

	public synchronized ProgressState update(long accountHash, UnaryOperator<ProgressState> update)
		throws IOException
	{
		ProgressState current = load(accountHash);
		ProgressState updated = Objects.requireNonNull(update.apply(current), "updated state");
		ProgressState next = new ProgressState(startingLevels, updated.getHighWaterLevels(),
			updated.getUnlockHistory(), updated.getCompletions());
		if (current.getHighWaterLevels().equals(next.getHighWaterLevels())
			&& current.getCompletions().equals(next.getCompletions())
			&& current.getUnlockHistory().equals(next.getUnlockHistory()))
		{
			return current;
		}
		save(accountHash, next);
		return next;
	}

	private void save(long accountHash, ProgressState state) throws IOException
	{
		Filepath target = profilePath(accountHash);
		Properties properties = new Properties();
		properties.setProperty("schema", "2");
		state.getHighWaterLevels().forEach((skill, level) ->
			properties.setProperty("skill." + skill, Integer.toString(level)));
		state.getCompletions().forEach((source, count) ->
			properties.setProperty("completion." + source.name(), Integer.toString(count)));
		properties.setProperty("history.count", Integer.toString(state.getUnlockHistory().size()));
		for (int i = 0; i < state.getUnlockHistory().size(); i++)
		{
			UnlockRecord record = state.getUnlockHistory().get(i);
			String prefix = "history." + i + ".";
			properties.setProperty(prefix + "pageId", Long.toString(record.getPageId()));
			properties.setProperty(prefix + "name", record.getName());
			properties.setProperty(prefix + "cost", Integer.toString(record.getCost()));
			properties.setProperty(prefix + "npcIds", record.getNpcIds().stream()
				.map(String::valueOf).collect(java.util.stream.Collectors.joining(",")));
		}
		directory.createDirectories();
		Filepath temporary = directory.createTempFile("dead-gielinor-", ".tmp");
		try
		{
			try (FileChannel channel = temporary.openFileChannel(StandardOpenOption.WRITE);
				OutputStream output = Channels.newOutputStream(channel))
			{
				properties.store(output, "Dead Gielinor account progress");
				output.flush();
				channel.force(true);
			}
			temporary.moveTo(target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		}
		finally
		{
			temporary.deleteIfExists();
		}
	}

	private Filepath profilePath(long accountHash)
	{
		if (accountHash == -1L)
		{
			throw new IllegalArgumentException("Account identity is not available");
		}
		return directory.joinSegment("account-" + Long.toUnsignedString(accountHash) + ".properties");
	}
}
