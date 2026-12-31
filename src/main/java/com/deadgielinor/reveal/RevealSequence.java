package com.deadgielinor.reveal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public final class RevealSequence<T>
{
	private static final long DURATION_MILLIS = 4000;
	private static final int CYCLE_FRAMES = 25;

	private final List<T> candidates;
	private final T winner;

	public RevealSequence(List<T> candidates, T winner)
	{
		this.candidates = Collections.unmodifiableList(new ArrayList<>(Objects.requireNonNull(candidates, "candidates")));
		this.winner = Objects.requireNonNull(winner, "winner");
		if (this.candidates.isEmpty() || this.candidates.stream().anyMatch(Objects::isNull))
		{
			throw new IllegalArgumentException("Reveal candidates cannot be empty or null");
		}
	}

	public boolean isComplete(long elapsedMillis)
	{
		return elapsedMillis >= DURATION_MILLIS;
	}

	public T frameAt(long elapsedMillis)
	{
		return frameAt(elapsedMillis, candidate -> true);
	}

	/** Spins through the showable candidates only, or through all of them if none can be shown. */
	public T frameAt(long elapsedMillis, Predicate<T> showable)
	{
		if (isComplete(elapsedMillis))
		{
			return winner;
		}
		double progress = Math.max(0, elapsedMillis) / (double) DURATION_MILLIS;
		int frame = (int) (CYCLE_FRAMES * (1 - (1 - progress) * (1 - progress)));
		List<T> shown = candidates.stream().filter(showable).collect(Collectors.toList());
		if (shown.isEmpty())
		{
			shown = candidates;
		}
		return shown.get(frame % shown.size());
	}
}
