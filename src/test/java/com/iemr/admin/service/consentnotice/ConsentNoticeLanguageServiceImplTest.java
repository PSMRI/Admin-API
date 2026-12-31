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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.iemr.admin.data.consentnotice.ConsentNoticeAudioType;
import com.iemr.admin.data.consentnotice.ConsentNoticeLanguageRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeMessageView;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/**
 * Unit tests for {@link ConsentNoticeLanguageServiceImpl}: text and three recordings in one call, all or nothing
 * (a temporary directory stands in for {@code consent-notice.audio-path}).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsentNoticeLanguageServiceImplTest {

	private static final byte[] MESSAGE = "message audio".getBytes(StandardCharsets.UTF_8);

	private static final byte[] DECLARATION = "declaration audio".getBytes(StandardCharsets.UTF_8);

	private static final byte[] GUARDIAN = "guardian audio".getBytes(StandardCharsets.UTF_8);

	private static final String OLD_MESSAGE = DRAFT_ID + "/hi-message-000000000000.mp3";

	@TempDir
	Path root;

	@Mock
	private ConsentLanguageRepository languageRepository;

	@Mock
	private ConsentNoticeRepository noticeRepository;

	@Mock
	private ConsentNoticeTranslationRepository translationRepository;

	private ConsentNoticeTranslation english;

	private ConsentNoticeTranslation hindi;

	private NoticeAudioFiles files;

	private ConsentNoticeLanguageServiceImpl service;

	@BeforeEach
	void setUp() throws IOException {
		NoticeFixtures.stubLanguages(languageRepository);
		NoticeFixtures.stubVersions(noticeRepository);
		english = row(DRAFT_ID, "en");
		english.setRepresentativeDeclaration("Guardian en");
		hindi = row(DRAFT_ID, "hi");
		hindi.setRepresentativeDeclaration("Guardian hi");
		hindi.setAudioRef(OLD_MESSAGE);
		hindi.setDeclarationAudioRef(DRAFT_ID + "/hi-declaration-000000000000.mp3");
		NoticeFixtures.stubRows(translationRepository, english, hindi);
		when(translationRepository.save(any(ConsentNoticeTranslation.class))).thenAnswer(i -> i.getArgument(0));
		write(OLD_MESSAGE);
		write(DRAFT_ID + "/hi-declaration-000000000000.mp3");
		files = spy(new NoticeAudioFiles(new ConsentAudioStore(root.toString(), 0)));
		service = new ConsentNoticeLanguageServiceImpl(
				new ConsentNoticeSupport(languageRepository, noticeRepository, translationRepository),
				translationRepository, files);
	}

	@AfterEach
	void tearDown() {
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.clearSynchronization();
		}
	}

	private void write(String relative) throws IOException {
		Files.createDirectories(root.resolve(relative).getParent());
		Files.write(root.resolve(relative), new byte[] { 1 });
	}

	private static ConsentNoticeRequest text(String language) {
		ConsentNoticeRequest r = new ConsentNoticeRequest();
		r.setProjectId(PROJECT);
		r.setContext("REGISTRATION");
		r.setLanguageCode(language);
		r.setCreatedBy("admin");
		if (!"en".equals(language)) {
			r.setBody("New body");
			r.setDeclaration("New declaration");
			r.setRepresentativeDeclaration("New guardian");
		}
		return r;
	}

	private static ConsentNoticeLanguageRequest request(ConsentNoticeRequest message) {
		ConsentNoticeLanguageRequest r = new ConsentNoticeLanguageRequest();
		r.setMessage(message);
		return r;
	}

	private static MockMultipartFile mp3(byte[] bytes) {
		return new MockMultipartFile("file", "a.mp3", "audio/mpeg", bytes);
	}

	private static String sha(byte[] bytes) {
		return NoticeTextHash.sha256Hex(bytes);
	}

	private static String ref(String language, String type, byte[] bytes) {
		return DRAFT_ID + "/" + language + "-" + type + "-" + sha(bytes).substring(0, 12) + ".mp3";
	}

	private static ConsentNoticeLanguageRequest allThree(ConsentNoticeRequest message) {
		ConsentNoticeLanguageRequest r = request(message);
		r.setMessageAudio(mp3(MESSAGE));
		r.setMessageAudioSha256(sha(MESSAGE));
		r.setDeclarationAudio(mp3(DECLARATION));
		r.setDeclarationAudioSha256(sha(DECLARATION));
		r.setGuardianAudio(mp3(GUARDIAN));
		r.setGuardianAudioSha256(sha(GUARDIAN));
		return r;
	}

	private String refusal(ConsentNoticeLanguageRequest request) {
		return assertThrows(ConsentNoticeException.class, () -> service.saveLanguage(request)).getMessage();
	}

	private long filesUnder(long noticeVersionId) throws IOException {
		try (Stream<Path> list = Files.list(root.resolve(String.valueOf(noticeVersionId)))) {
			return list.count();
		}
	}

	@Test
	void savesTheTextAndAllThreeRecordingsInOneSave() {
		NoticeMessageView view = service.saveLanguage(allThree(text("hi")));

		verify(translationRepository, times(1)).save(hindi);
		assertEquals("New body", hindi.getBody());
		assertEquals(2, hindi.getTextHashVersion());
		assertEquals(ref("hi", "message", MESSAGE), view.getAudioRef());
		assertEquals(sha(MESSAGE), view.getAudioSha256());
		assertEquals(ref("hi", "declaration", DECLARATION), view.getDeclarationAudioRef());
		assertEquals(sha(DECLARATION), view.getDeclarationAudioSha256());
		assertEquals(ref("hi", "guardian", GUARDIAN), view.getRepresentativeDeclarationAudioRef());
		assertEquals(sha(GUARDIAN), view.getRepresentativeDeclarationAudioSha256());
		assertEquals("New guardian", view.getRepresentativeDeclaration());
		assertTrue(Files.exists(root.resolve(ref("hi", "guardian", GUARDIAN))));
		assertFalse(Files.exists(root.resolve(OLD_MESSAGE)));
	}

	@Test
	void textOnlyKeepsTheRecordings() {
		ConsentNoticeLanguageRequest r = request(text("hi"));
		r.setMessageAudio(new MockMultipartFile("messageAudio", new byte[0]));
		r.setRemoveAudio(" ");

		NoticeMessageView view = service.saveLanguage(r);

		assertEquals(OLD_MESSAGE, view.getAudioRef());
		assertTrue(Files.exists(root.resolve(OLD_MESSAGE)));
		verify(files, never()).write(any(), any(), any(), any());
	}

	@Test
	void removesRecordingsAfterTheSave() {
		ConsentNoticeLanguageRequest r = request(text("hi"));
		r.setGuardianAudio(mp3(GUARDIAN));
		r.setGuardianAudioSha256(sha(GUARDIAN));
		r.setRemoveAudio("message, ,declaration");

		NoticeMessageView view = service.saveLanguage(r);

		assertNull(view.getAudioRef());
		assertNull(view.getDeclarationAudioRef());
		assertEquals(ref("hi", "guardian", GUARDIAN), view.getRepresentativeDeclarationAudioRef());
		assertFalse(Files.exists(root.resolve(OLD_MESSAGE)));
		assertFalse(Files.exists(root.resolve(DRAFT_ID + "/hi-declaration-000000000000.mp3")));
	}

	@Test
	void englishSavesOnlyRecordings() {
		ConsentNoticeLanguageRequest r = request(text("en"));
		r.setDeclarationAudio(mp3(DECLARATION));
		r.setDeclarationAudioSha256(sha(DECLARATION));

		NoticeMessageView view = service.saveLanguage(r);

		assertEquals(ref("en", "declaration", DECLARATION), view.getDeclarationAudioRef());
		assertEquals("Body en", english.getBody());
		assertEquals("admin", english.getModifiedBy());
		verify(translationRepository).save(english);
	}

	@Test
	void englishCanRemoveARecording() throws IOException {
		english.setAudioRef(DRAFT_ID + "/en-message-000000000000.mp3");
		write(DRAFT_ID + "/en-message-000000000000.mp3");
		ConsentNoticeLanguageRequest r = request(text("en"));
		r.setRemoveAudio("MESSAGE");

		assertNull(service.saveLanguage(r).getAudioRef());
		assertFalse(Files.exists(root.resolve(DRAFT_ID + "/en-message-000000000000.mp3")));
	}

	@Test
	void englishRefusesTextAndAnEmptyRequest() {
		ConsentNoticeRequest withText = text("en");
		withText.setHelplineScript("x");
		assertTrue(refusal(request(withText)).contains("saveDraft"));
		assertTrue(refusal(request(text("en"))).startsWith("Nothing to save"));
	}

	@Test
	void refusesInvalidRequestsBeforeWritingAnything() throws IOException {
		assertTrue(refusal(null).startsWith("message is required"));
		assertTrue(refusal(request(null)).startsWith("message is required"));
		ConsentNoticeRequest noBody = text("hi");
		noBody.setBody(null);
		assertTrue(refusal(request(noBody)).contains("body"));
		ConsentNoticeRequest noUser = text("hi");
		noUser.setCreatedBy(null);
		assertTrue(refusal(request(noUser)).contains("createdBy"));

		ConsentNoticeLanguageRequest shaOnly = request(text("hi"));
		shaOnly.setDeclarationAudioSha256(sha(DECLARATION));
		assertEquals("declarationAudioSha256 is sent without declarationAudio", refusal(shaOnly));

		ConsentNoticeLanguageRequest badType = allThree(text("hi"));
		badType.setGuardianAudio(new MockMultipartFile("g", "g.mp4", "video/mp4", GUARDIAN));
		assertTrue(refusal(badType).startsWith("guardianAudio must be mp3"));

		ConsentNoticeLanguageRequest badSha = allThree(text("hi"));
		badSha.setMessageAudioSha256(sha(GUARDIAN));
		assertEquals("messageAudioSha256 does not match messageAudio; upload it again", refusal(badSha));

		ConsentNoticeLanguageRequest noSha = allThree(text("hi"));
		noSha.setMessageAudioSha256(null);
		assertTrue(refusal(noSha).startsWith("messageAudioSha256 is required"));

		ConsentNoticeLanguageRequest badRemove = request(text("hi"));
		badRemove.setRemoveAudio("VIDEO");
		assertTrue(refusal(badRemove).contains("audioType"));

		ConsentNoticeLanguageRequest both = allThree(text("hi"));
		both.setRemoveAudio("GUARDIAN");
		assertEquals("GUARDIAN is both uploaded and in removeAudio", refusal(both));

		ConsentNoticeRequest noGuardian = text("ur");
		noGuardian.setRepresentativeDeclaration(null);
		assertTrue(refusal(request(noGuardian)).contains("representativeDeclaration"));

		ConsentNoticeRequest revisit = text("hi");
		revisit.setContext("REVISIT");
		assertTrue(refusal(request(revisit)).startsWith("Save the English message first"));

		verify(files, never()).write(any(), any(), any(), any());
		verify(translationRepository, never()).save(any());
		assertEquals(2, filesUnder(DRAFT_ID));
	}

	@Test
	void aRecordingNeedsItsTextAfterTheTextIsApplied() {
		english.setRepresentativeDeclaration(null);
		ConsentNoticeRequest message = text("hi");
		message.setRepresentativeDeclaration(" ");

		assertTrue(refusal(allThree(message)).contains("no guardian message"));
		verify(files, never()).write(any(), any(), any(), any());
	}

	@Test
	void aFailedWriteDeletesTheFilesAlreadyWritten() throws IOException {
		doThrow(new UncheckedIOException("disk full", new IOException())).when(files).write(any(), any(),
				eq(ConsentNoticeAudioType.GUARDIAN), any());

		assertThrows(UncheckedIOException.class, () -> service.saveLanguage(allThree(text("hi"))));

		assertFalse(Files.exists(root.resolve(ref("hi", "message", MESSAGE))));
		assertFalse(Files.exists(root.resolve(ref("hi", "declaration", DECLARATION))));
		assertTrue(Files.exists(root.resolve(OLD_MESSAGE)));
		verify(translationRepository, never()).save(any());
	}

	@Test
	void aFailedSaveDeletesTheNewFiles() {
		when(translationRepository.save(any(ConsentNoticeTranslation.class)))
				.thenThrow(new DataIntegrityViolationException("dup"));
		assertTrue(refusal(allThree(text("hi"))).contains("reload"));
		assertFalse(Files.exists(root.resolve(ref("hi", "message", MESSAGE))));
		assertTrue(Files.exists(root.resolve(OLD_MESSAGE)));

		NoticeFixtures.stubRows(translationRepository, row(DRAFT_ID, "hi"));
		when(translationRepository.save(any(ConsentNoticeTranslation.class)))
				.thenThrow(new IllegalStateException("db down"));
		assertThrows(IllegalStateException.class, () -> service.saveLanguage(allThree(text("hi"))));
		assertFalse(Files.exists(root.resolve(ref("hi", "guardian", GUARDIAN))));
	}

	@Test
	void oldFilesGoOnCommitAndNewFilesOnRollback() {
		TransactionSynchronizationManager.initSynchronization();
		service.saveLanguage(allThree(text("hi")));
		assertTrue(Files.exists(root.resolve(OLD_MESSAGE)));
		TransactionSynchronizationManager.getSynchronizations().get(0)
				.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
		assertFalse(Files.exists(root.resolve(OLD_MESSAGE)));
		TransactionSynchronizationManager.clearSynchronization();

		hindi.setAudioRef(OLD_MESSAGE);
		TransactionSynchronizationManager.initSynchronization();
		ConsentNoticeLanguageRequest again = allThree(text("hi"));
		again.setMessageAudio(mp3(GUARDIAN));
		again.setMessageAudioSha256(sha(GUARDIAN));
		service.saveLanguage(again);
		TransactionSynchronizationManager.getSynchronizations().get(0)
				.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertFalse(Files.exists(root.resolve(ref("hi", "message", GUARDIAN))));
		assertTrue(Files.exists(root.resolve(ref("hi", "declaration", DECLARATION))));
	}
}
