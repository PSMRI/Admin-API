/*
* AMRIT – Accessible Medical Records via Integrated Technologies 
* Integrated EHR (Electronic Health Records) Solution 
*
* Copyright (C) "Piramal Swasthya Management and Research Institute" 
*
* This file is part of AMRIT.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program.  If not, see https://www.gnu.org/licenses/.
*/
package com.iemr.admin.service.consentnotice;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit tests for {@link ConsentAudioStore}: the size limit and paths that stay inside the directory. */
class ConsentAudioStoreTest {

	@TempDir
	Path root;

	@Test
	void theLimitDefaultsToFiveMegabytes() {
		assertEquals(ConsentAudioStore.DEFAULT_MAX_BYTES, new ConsentAudioStore(root.toString(), 0).maxBytes());
		assertEquals(ConsentAudioStore.DEFAULT_MAX_BYTES, new ConsentAudioStore(root.toString(), -1).maxBytes());
		assertEquals(10, new ConsentAudioStore(root.toString(), 10).maxBytes());
	}

	@Test
	void pathsCannotLeaveTheDirectory() {
		ConsentAudioStore store = new ConsentAudioStore(root.toString(), 0);

		assertEquals(root.toAbsolutePath().normalize().resolve("11/hi-message-a.mp3"),
				store.resolve("11/x/../hi-message-a.mp3"));
		assertThrows(ConsentNoticeException.class, () -> store.resolve("../outside.mp3"));
		assertThrows(ConsentNoticeException.class, () -> store.resolve("/etc/passwd"));
		assertThrows(ConsentNoticeException.class, () -> store.resolve(""));
		assertThrows(ConsentNoticeException.class, () -> store.resolve(null));
	}

	@Test
	void noDirectoryMeansNothingCanBeStored() {
		assertThrows(ConsentNoticeException.class, () -> new ConsentAudioStore(null, 0).resolve("a.mp3"));
	}

	@Test
	void deleteIgnoresMissingFilesAndRefusedPaths() throws Exception {
		ConsentAudioStore store = new ConsentAudioStore(root.toString(), 0);
		store.write("11/a.mp3", new byte[] { 1 });
		assertTrue(Files.exists(root.resolve("11/a.mp3")));

		store.delete("11/a.mp3");

		assertTrue(Files.notExists(root.resolve("11/a.mp3")));
		assertDoesNotThrow(() -> store.delete("11/a.mp3"));
		assertDoesNotThrow(() -> store.delete("../a.mp3"));
		Files.write(root.resolve("11/b.mp3"), new byte[] { 1 });
		assertDoesNotThrow(() -> store.delete("11"));
	}
}
