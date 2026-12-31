package com.deadgielinor.progression;

import com.deadgielinor.catalog.Catalog;
import com.deadgielinor.catalog.CatalogEntry;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;
import java.util.Random;
import net.runelite.client.util.Filepath;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ChallengeSessionTest
{
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	private Filepath root()
	{
		return Filepath.Unchecked.getRooted(temp.getRoot().toPath());
	}

	@Test
	public void pausesAndSeparatesAccountsAcrossTransitions() throws Exception
	{
		Map<String, Integer> starting = Collections.singletonMap("WOODCUTTING", 1);
		ProfileStore store = new ProfileStore(root(), starting);
		Catalog catalog = new Catalog(Collections.singletonList(new CatalogEntry(1, "Aggie",
			Collections.singleton(120), true)));
		ChallengeSession session = new ChallengeSession(store, starting, catalog, new Random(1));
		session.refresh(1, true, true, true, Collections.singletonMap("WOODCUTTING", 3));
		assertEquals(2, session.getSnapshot().get().getState().getAvailableRolls());
		assertEquals("Aggie", session.roll(false, 1000).getName());
		assertEquals(1, session.getSnapshot().get().getState().getAvailableRolls());
		assertEquals(Collections.singleton(1L), session.getSnapshot().get().getUnlockedPages());
		assertEquals(Collections.singleton(120), session.getSnapshot().get().getRetainedNpcIds());
		assertEquals(1, store.load(1).getUnlockHistory().size());

		session.refresh(1, true, false, true, Collections.singletonMap("WOODCUTTING", 3));
		assertFalse(session.getSnapshot().isPresent());
		assertThrows(IllegalStateException.class, () -> session.roll(false, 1000));
		session.refresh(2, true, true, true, Collections.singletonMap("WOODCUTTING", 2));
		assertEquals(2, session.getSnapshot().get().getAccountHash());
		assertEquals(0, session.getSnapshot().get().getState().getUnlockHistory().size());
		session.refresh(1, true, true, true, Collections.singletonMap("WOODCUTTING", 3));
		assertEquals(1, session.getSnapshot().get().getState().getUnlockHistory().size());
		session.reset();
		assertEquals(2, session.getSnapshot().get().getState().getAvailableRolls());
		assertTrue(store.load(1).getUnlockHistory().isEmpty());
	}

	@Test
	public void storageFailurePausesInsteadOfKeepingStaleAccount() throws Exception
	{
		Map<String, Integer> starting = Collections.singletonMap("WOODCUTTING", 1);
		ProfileStore store = new ProfileStore(root(), starting);
		ChallengeSession session = new ChallengeSession(store, starting,
			new Catalog(Collections.emptyList()), new Random(1));
		session.refresh(1, true, true, true, Collections.singletonMap("WOODCUTTING", 2));
		Files.createDirectory(temp.getRoot().toPath().resolve("account-2.properties"));
		assertThrows(java.io.IOException.class,
			() -> session.refresh(2, true, true, true, Collections.singletonMap("WOODCUTTING", 2)));
		assertFalse(session.getSnapshot().isPresent());
	}

	@Test
	public void rollStorageFailurePausesTheSession() throws Exception
	{
		Map<String, Integer> starting = Collections.singletonMap("WOODCUTTING", 1);
		ProfileStore store = new ProfileStore(root(), starting);
		Catalog catalog = new Catalog(Collections.singletonList(new CatalogEntry(1, "Aggie",
			Collections.singleton(120), true)));
		ChallengeSession session = new ChallengeSession(store, starting, catalog, new Random(1));
		session.refresh(1, true, true, true, Collections.singletonMap("WOODCUTTING", 2));
		java.nio.file.Path profile = temp.getRoot().toPath().resolve("account-1.properties");
		Files.delete(profile);
		Files.createDirectory(profile);
		assertThrows(java.io.IOException.class, () -> session.roll(false, 1000));
		assertFalse(session.getSnapshot().isPresent());
	}
}
