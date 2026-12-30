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

import static com.iemr.admin.service.consentnotice.NoticeFixtures.DRAFT_ID;
import static com.iemr.admin.service.consentnotice.NoticeFixtures.PROJECT;
import static com.iemr.admin.service.consentnotice.NoticeFixtures.row;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.iemr.admin.data.consentnotice.ConsentNoticeAudioRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeAudioView;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/**
 * Unit tests for {@link ConsentNoticeAudioServiceImpl}: file checks, the stored path, replacing and deleting files
 * after commit (a temporary directory stands in for {@code consent-notice.audio-path}).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsentNoticeAudioServiceImplTest {

	private static final byte[] AUDIO = "fake mp3 bytes".getBytes(StandardCharsets.UTF_8);

	private static final String SHA = NoticeTextHash.sha256Hex(AUDIO);

	@TempDir
	Path root;

	@Mock
	private ConsentLanguageRepository languageRepository;

	@Mock
	private ConsentNoticeRepository noticeRepository;

	@Mock
	private ConsentNoticeTranslationRepository translationRepository;

	private ConsentNoticeTranslation hindi;

	private ConsentNoticeAudioServiceImpl service;

	@BeforeEach
	void setUp() {
		NoticeFixtures.stubLanguages(languageRepository);
		NoticeFixtures.stubVersions(noticeRepository);
		hindi = row(DRAFT_ID, "hi");
		NoticeFixtures.stubRows(translationRepository, row(DRAFT_ID, "en"), hindi);
		service = service(new ConsentAudioStore(root.toString(), 0));
	}

	@AfterEach
	void tearDown() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private ConsentNoticeAudioServiceImpl service(ConsentAudioStore store) {
		return new ConsentNoticeAudioServiceImpl(
				new ConsentNoticeSupport(languageRepository, noticeRepository, translationRepository),
				translationRepository, new NoticeAudioFiles(store));
	}

	private static ConsentNoticeAudioRequest upload(String language, String type, MultipartFile file) {
		return new ConsentNoticeAudioRequest(PROJECT, "REGISTRATION", language, type, SHA.toUpperCase(), "admin",
				file);
	}

	private static MockMultipartFile mp3() {
		return new MockMultipartFile("file", "a.mp3", "audio/mpeg", AUDIO);
	}

	private static String ref(String language, String type, String ext) {
		return DRAFT_ID + "/" + language + "-" + type + "-" + SHA.substring(0, 12) + "." + ext;
	}

	private static ConsentNoticeRequest delete(String language, String type) {
		ConsentNoticeRequest r = new ConsentNoticeRequest();
		r.setProjectId(PROJECT);
		r.setContext("REGISTRATION");
		r.setLanguageCode(language);
		r.setAudioType(type);
		r.setModifiedBy("editor");
		return r;
	}

	private Path oldFile(String relative) throws IOException {
		Path old = root.resolve(relative);
		Files.createDirectories(old.getParent());
		Files.write(old, new byte[] { 1 });
		return old;
	}

	private String refusal(Runnable call) {
		return assertThrows(ConsentNoticeException.class, call::run).getMessage();
	}

	// ---- upload

	@Test
	void storesTheRecordingAndItsReference() throws IOException {
		NoticeAudioView view = service.uploadAudio(upload("hi", "message", mp3()));

		String expected = ref("hi", "message", "mp3");
		assertEquals(new NoticeAudioView("hi", "MESSAGE", expected, SHA), view);
		assertArrayEquals(AUDIO, Files.readAllBytes(root.resolve(expected)));
		assertEquals(expected, hindi.getAudioRef());
		assertEquals(SHA, hindi.getAudioSha256());
		assertEquals("admin", hindi.getModifiedBy());
		verify(translationRepository).save(hindi);
	}

	@Test
	void eachTypeAndContentTypeHasItsColumnAndExtension() {
		hindi.setRepresentativeDeclaration("Guardian");

		service.uploadAudio(upload("hi", "declaration", new MockMultipartFile("file", "a", "audio/WEBM; codecs=opus",
				AUDIO)));
		service.uploadAudio(upload("hi", "GUARDIAN", new MockMultipartFile("file", "a", "audio/x-wav", AUDIO)));
		service.uploadAudio(upload("en", "MESSAGE", new MockMultipartFile("file", "a", "audio/x-m4a", AUDIO)));

		assertEquals(ref("hi", "declaration", "webm"), hindi.getDeclarationAudioRef());
		assertEquals(SHA, hindi.getDeclarationAudioSha256());
		assertEquals(ref("hi", "guardian", "wav"), hindi.getRepresentativeDeclarationAudioRef());
		assertEquals(SHA, hindi.getRepresentativeDeclarationAudioSha256());
		assertTrue(Files.exists(root.resolve(ref("en", "message", "m4a"))));
	}

	@Test
	void replacingARecordingDeletesTheOldFileOfTheDraftOnly() throws IOException {
		Path old = oldFile("11/hi-message-000000000000.mp3");
		hindi.setAudioRef("11/hi-message-000000000000.mp3");
		service.uploadAudio(upload("hi", "MESSAGE", mp3()));
		assertFalse(Files.exists(old));

		Path otherVersion = oldFile("10/hi-declaration-000000000000.mp3");
		hindi.setDeclarationAudioRef("10/hi-declaration-000000000000.mp3");
		service.uploadAudio(upload("hi", "DECLARATION", mp3()));
		assertTrue(Files.exists(otherVersion));

		service.uploadAudio(upload("hi", "MESSAGE", mp3()));
		assertTrue(Files.exists(root.resolve(ref("hi", "message", "mp3"))));
	}

	@Test
	void inATransactionTheOldFileGoesOnCommitAndTheNewOneOnRollback() throws IOException {
		Path old = oldFile("11/hi-message-000000000000.mp3");
		hindi.setAudioRef("11/hi-message-000000000000.mp3");
		TransactionSynchronizationManager.initSynchronization();

		service.uploadAudio(upload("hi", "MESSAGE", mp3()));
		assertTrue(Files.exists(old));
		TransactionSynchronizationManager.getSynchronizations().get(0)
				.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
		assertFalse(Files.exists(old));

		TransactionSynchronizationManager.clearSynchronization();
		TransactionSynchronizationManager.initSynchronization();
		Path kept = oldFile("11/hi-declaration-000000000000.mp3");
		hindi.setDeclarationAudioRef("11/hi-declaration-000000000000.mp3");
		service.uploadAudio(upload("hi", "DECLARATION", mp3()));
		Path added = root.resolve(ref("hi", "declaration", "mp3"));
		assertTrue(Files.exists(added));
		TransactionSynchronizationManager.getSynchronizations().get(0)
				.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertFalse(Files.exists(added));
		assertTrue(Files.exists(kept));
	}

	@Test
	void refusesAMissingOrWrongFile() {
		assertTrue(refusal(() -> service.uploadAudio(upload("hi", "MESSAGE", null))).contains("file is required"));
		assertTrue(refusal(() -> service.uploadAudio(
				upload("hi", "MESSAGE", new MockMultipartFile("file", "a", "audio/mpeg", new byte[0]))))
				.contains("file is required"));
		assertTrue(refusal(() -> service.uploadAudio(
				upload("hi", "MESSAGE", new MockMultipartFile("file", "a", "video/mp4", AUDIO)))).contains("mp3"));
		assertTrue(refusal(() -> service.uploadAudio(
				upload("hi", "MESSAGE", new MockMultipartFile("file", "a", null, AUDIO)))).contains("mp3"));
		ConsentNoticeAudioRequest noSha = upload("hi", "MESSAGE", mp3());
		noSha.setSha256(null);
		assertTrue(refusal(() -> service.uploadAudio(noSha)).contains("64 hex"));
		noSha.setSha256("abc");
		assertTrue(refusal(() -> service.uploadAudio(noSha)).contains("64 hex"));
		noSha.setSha256("0".repeat(64));
		assertTrue(refusal(() -> service.uploadAudio(noSha)).contains("does not match"));
		verify(translationRepository, never()).save(any());
	}

	@Test
	void refusesARecordingOverTheLimit() throws IOException {
		ConsentNoticeAudioServiceImpl small = service(new ConsentAudioStore(root.toString(), 4));
		assertTrue(refusal(() -> small.uploadAudio(upload("hi", "MESSAGE", mp3()))).contains("larger than 4 bytes"));

		MultipartFile lying = mock(MultipartFile.class);
		when(lying.isEmpty()).thenReturn(false);
		when(lying.getContentType()).thenReturn("audio/ogg");
		when(lying.getSize()).thenReturn(1L);
		when(lying.getBytes()).thenReturn(AUDIO);
		assertTrue(refusal(() -> small.uploadAudio(upload("hi", "MESSAGE", lying))).contains("larger than"));

		when(lying.getBytes()).thenThrow(new IOException("broken"));
		assertThrows(UncheckedIOException.class, () -> small.uploadAudio(upload("hi", "MESSAGE", lying)));
	}

	@Test
	void refusesWithoutAMessageOrItsText() {
		assertEquals("Save the Urdu message first",
				refusal(() -> service.uploadAudio(upload("ur", "MESSAGE", mp3()))));
		assertTrue(refusal(() -> service.uploadAudio(upload("hi", "GUARDIAN", mp3()))).contains("guardian message"));
		hindi.setDeclaration(" ");
		assertTrue(refusal(() -> service.uploadAudio(upload("hi", "DECLARATION", mp3())))
				.contains("patient declaration"));
		hindi.setBody(null);
		assertTrue(refusal(() -> service.uploadAudio(upload("hi", "MESSAGE", mp3()))).contains("consent message"));
	}

	@Test
	void refusesInvalidFields() {
		assertTrue(refusal(() -> service.uploadAudio(null)).contains("required"));
		assertTrue(refusal(() -> service.uploadAudio(upload("hi", "VIDEO", mp3()))).contains("audioType"));
		assertTrue(refusal(() -> service.uploadAudio(upload("hi", null, mp3()))).contains("audioType"));
		ConsentNoticeAudioRequest noUser = upload("hi", "MESSAGE", mp3());
		noUser.setCreatedBy(" ");
		assertTrue(refusal(() -> service.uploadAudio(noUser)).contains("createdBy"));
		ConsentNoticeAudioRequest noDraft = upload("hi", "MESSAGE", mp3());
		noDraft.setContext("REVISIT");
		assertTrue(refusal(() -> service.uploadAudio(noDraft)).startsWith("Save the English message first"));
	}

	@Test
	void refusesWhenNoDirectoryIsSetOrItCannotBeWritten() throws IOException {
		ConsentNoticeAudioServiceImpl unset = service(new ConsentAudioStore(" ", 0));
		assertTrue(refusal(() -> unset.uploadAudio(upload("hi", "MESSAGE", mp3()))).contains("audio-path"));

		Path file = Files.write(root.resolve("not-a-directory"), new byte[] { 1 });
		ConsentNoticeAudioServiceImpl broken = service(new ConsentAudioStore(file.toString(), 0));
		assertThrows(UncheckedIOException.class, () -> broken.uploadAudio(upload("hi", "MESSAGE", mp3())));
		verify(translationRepository, never()).save(any());
	}

	// ---- delete

	@Test
	void deletingARecordingClearsItAndRemovesTheFile() throws IOException {
		Path old = oldFile("11/hi-declaration-000000000000.mp3");
		hindi.setDeclarationAudioRef("11/hi-declaration-000000000000.mp3");
		hindi.setDeclarationAudioSha256(SHA);

		NoticeAudioView view = service.deleteAudio(delete("hi", "DECLARATION"));

		assertEquals(new NoticeAudioView("hi", "DECLARATION", null, null), view);
		assertNull(hindi.getDeclarationAudioRef());
		assertNull(hindi.getDeclarationAudioSha256());
		assertEquals("editor", hindi.getModifiedBy());
		assertFalse(Files.exists(old));
	}

	@Test
	void deletingInATransactionWaitsForTheCommit() throws IOException {
		Path old = oldFile("11/hi-message-000000000000.mp3");
		hindi.setAudioRef("11/hi-message-000000000000.mp3");
		TransactionSynchronizationManager.initSynchronization();

		service.deleteAudio(delete("hi", "MESSAGE"));
		TransactionSynchronization sync = TransactionSynchronizationManager.getSynchronizations().get(0);
		sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertTrue(Files.exists(old));
		sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
		assertFalse(Files.exists(old));
	}

	@Test
	void deletingAMissingRecordingChangesNothing() {
		NoticeAudioView view = service.deleteAudio(delete("hi", "GUARDIAN"));

		assertEquals("GUARDIAN", view.getAudioType());
		verify(translationRepository, never()).save(any());
	}

	@Test
	void deleteRefusesInvalidRequests() {
		assertTrue(refusal(() -> service.deleteAudio(null)).contains("required"));
		assertEquals("Save the Urdu message first", refusal(() -> service.deleteAudio(delete("ur", "MESSAGE"))));
		ConsentNoticeRequest noUser = delete("hi", "MESSAGE");
		noUser.setModifiedBy(null);
		assertTrue(refusal(() -> service.deleteAudio(noUser)).contains("modifiedBy"));
	}
}
