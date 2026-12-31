package com.deadgielinor.reveal;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class RevealSequenceTest
{
	@Test
	public void revealsTheCommittedWinnerAtTheEnd()
	{
		RevealSequence<String> sequence = new RevealSequence<>(Arrays.asList("a", "b", "c"), "winner");
		assertFalse(sequence.isComplete(3999));
		assertTrue(sequence.isComplete(4000));
		assertEquals("winner", sequence.frameAt(4000));
		assertEquals("winner", sequence.frameAt(10000));
	}

	@Test
	public void spinSkipsCandidatesThatCannotBeShown()
	{
		RevealSequence<String> sequence = new RevealSequence<>(Arrays.asList("a", "b", "c"), "winner");
		assertEquals("c", sequence.frameAt(0, "c"::equals));
		assertEquals("c", sequence.frameAt(81, "c"::equals));
		assertEquals("b", sequence.frameAt(81, candidate -> false));
		assertEquals("winner", sequence.frameAt(4000, "c"::equals));
	}

	@Test
	public void cyclesFasterAtTheBeginning()
	{
		RevealSequence<String> sequence = new RevealSequence<>(Arrays.asList("a", "b", "c"), "winner");
		assertEquals(sequence.frameAt(0), sequence.frameAt(-1));
		assertEquals("a", sequence.frameAt(0));
		assertEquals("b", sequence.frameAt(81));
		assertEquals(sequence.frameAt(3800), sequence.frameAt(3999));
		assertThrows(IllegalArgumentException.class, () -> new RevealSequence<>(Collections.emptyList(), "winner"));
	}
}
