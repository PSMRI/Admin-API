/*
* AMRIT – Accessible Medical Records via Integrated Technology 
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

import static com.iemr.admin.service.consentnotice.NoticeFixtures.CONTEXT;
import static com.iemr.admin.service.consentnotice.NoticeFixtures.DRAFT_ID;
import static com.iemr.admin.service.consentnotice.NoticeFixtures.PROJECT;
import static com.iemr.admin.service.consentnotice.NoticeFixtures.PUBLISHED_ID;
import static com.iemr.admin.service.consentnotice.NoticeFixtures.row;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;

import com.iemr.admin.data.consentnotice.ConsentLanguageView;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeMessageView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView.LanguageStatusView;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/** Unit tests for {@link ConsentNoticeServiceImpl}: language master, status per language, read and save a message. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsentNoticeServiceImplTest {

	@Mock
	private ConsentLanguageRepository languageRepository;

	@Mock
	private ConsentNoticeRepository noticeRepository;

	@Mock
	private ConsentNoticeTranslationRepository translationRepository;

	private ConsentNoticeServiceImpl service;

	@BeforeEach
	void setUp() {
		NoticeFixtures.stubLanguages(languageRepository);
		NoticeFixtures.stubVersions(noticeRepository);
		when(translationRepository.save(any(ConsentNoticeTranslation.class))).thenAnswer(i -> i.getArgument(0));
		service = new ConsentNoticeServiceImpl(
				new ConsentNoticeSupport(languageRepository, noticeRepository, translationRepository),
				translationRepository);
	}

	private static ConsentNoticeRequest request(String language) {
		ConsentNoticeRequest r = new ConsentNoticeRequest();
		r.setProjectId(PROJECT);
		r.setContext(" registration ");
		r.setLanguageCode(language);
		return r;
	}

	private static ConsentNoticeRequest message(String language) {
		ConsentNoticeRequest r = request(language);
		r.setBody(" Hindi body ");
		r.setDataItems("Items");
		r.setRetention(" ");
		r.setDeclaration("Hindi declaration");
		r.setHelplineScript("Script");
		r.setCreatedBy(" admin ");
		return r;
	}

	private String refusal(Runnable call) {
		return assertThrows(ConsentNoticeException.class, call::run).getMessage();
	}

	// ---- languages

	@Test
	void listsTheActiveLanguagesInOrder() {
		List<ConsentLanguageView> languages = service.getLanguages();

		assertEquals(List.of("en", "hi", "ur"), languages.stream().map(ConsentLanguageView::getLanguageCode).toList());
		assertTrue(languages.get(0).getMandatory());
		assertFalse(languages.get(2).getMandatory());
		assertEquals("RTL", languages.get(2).getTextDirection());
		assertEquals("Urdu native", languages.get(2).getNativeName());
		assertEquals(23, languages.get(2).getDisplayRank());
	}

	// ---- status per language

	@Test
	void showsWhatTheDraftAndThePublishedVersionHavePerLanguage() {
		ConsentNoticeTranslation draftEn = row(DRAFT_ID, "en");
		draftEn.setRepresentativeDeclaration("Guardian");
		draftEn.setAudioRef("11/en-message-abc.mp3");
		draftEn.setDeclarationAudioRef("11/en-declaration-abc.mp3");
		draftEn.setRepresentativeDeclarationAudioRef("11/en-guardian-abc.mp3");
		ConsentNoticeTranslation draftHi = row(DRAFT_ID, "hi");
		draftHi.setDeclaration(null);
		ConsentNoticeTranslation publishedHi = row(PUBLISHED_ID, "hi");
		publishedHi.setMachineTranslated(true);
		when(translationRepository.findByNoticeVersionIdInAndDeletedFalse(List.of(DRAFT_ID, PUBLISHED_ID)))
				.thenReturn(List.of(draftEn, draftHi, publishedHi));

		NoticeMessagesView view = service.getMessages(request(null));

		assertEquals(PROJECT, view.getProjectId());
		assertEquals(CONTEXT, view.getContext());
		assertEquals(DRAFT_ID, view.getDraft().getNoticeVersionId());
		assertEquals(2, view.getDraft().getVersionNo());
		assertEquals(PUBLISHED_ID, view.getPublished().getNoticeVersionId());
		LanguageStatusView en = view.getLanguages().get(0);
		assertTrue(en.getDraft().getHasMessage() && en.getDraft().getHasGuardianMessage()
				&& en.getDraft().getHasMessageAudio() && en.getDraft().getHasDeclarationAudio()
				&& en.getDraft().getHasGuardianAudio());
		assertFalse(en.getDraft().getMachineTranslated());
		assertNull(en.getPublished());
		LanguageStatusView hi = view.getLanguages().get(1);
		assertFalse(hi.getDraft().getHasDeclaration());
		assertFalse(hi.getDraft().getHasMessageAudio());
		assertTrue(hi.getPublished().getMachineTranslated());
		assertEquals("Hindi", hi.getLanguageName());
		LanguageStatusView ur = view.getLanguages().get(2);
		assertNull(ur.getDraft());
		assertNull(ur.getPublished());
	}

	@Test
	void aProjectWithoutVersionsHasNoStatus() {
		when(noticeRepository.findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(PROJECT,
				"REVISIT", ConsentNotice.DRAFT)).thenReturn(Optional.empty());
		ConsentNoticeRequest r = request(null);
		r.setContext("REVISIT");

		NoticeMessagesView view = service.getMessages(r);

		assertNull(view.getDraft());
		assertNull(view.getPublished());
		assertEquals(3, view.getLanguages().size());
		verify(translationRepository, never()).findByNoticeVersionIdInAndDeletedFalse(anyCollection());
	}

	@Test
	void onlyAPublishedVersionIsShownWithoutADraft() {
		when(noticeRepository.findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(PROJECT,
				CONTEXT, ConsentNotice.DRAFT)).thenReturn(Optional.empty());
		when(translationRepository.findByNoticeVersionIdInAndDeletedFalse(List.of(PUBLISHED_ID)))
				.thenReturn(List.of(row(PUBLISHED_ID, "en")));

		NoticeMessagesView view = service.getMessages(request(null));

		assertNull(view.getDraft());
		assertNull(view.getLanguages().get(0).getDraft());
		assertTrue(view.getLanguages().get(0).getPublished().getHasMessage());
	}

	@Test
	void getMessagesRefusesAMissingProjectOrContext() {
		assertTrue(refusal(() -> service.getMessages(null)).contains("projectId and context"));
		ConsentNoticeRequest r = request(null);
		r.setProjectId(0);
		assertTrue(refusal(() -> service.getMessages(r)).contains("projectId"));
		r.setProjectId(null);
		assertTrue(refusal(() -> service.getMessages(r)).contains("projectId"));
		r.setProjectId(PROJECT);
		r.setContext("OTHER");
		assertTrue(refusal(() -> service.getMessages(r)).contains("context"));
		r.setContext(null);
		assertTrue(refusal(() -> service.getMessages(r)).contains("context"));
	}

	// ---- one message

	@Test
	void getsOneMessageWithItsRecordings() {
		ConsentNoticeTranslation hi = row(DRAFT_ID, "hi");
		hi.setDataItems("D");
		hi.setRetention("R");
		hi.setRecipients("Rc");
		hi.setWithdrawalInfo("W");
		hi.setGrievanceInfo("G");
		hi.setRepresentativeDeclaration("Guardian");
		hi.setHelplineScript("H");
		hi.setAudioRef("a");
		hi.setDeclarationAudioRef("b");
		hi.setRepresentativeDeclarationAudioRef("c");
		hi.setTextHash("hash");
		hi.setModifiedBy("editor");
		NoticeFixtures.stubRows(translationRepository, hi);
		ConsentNoticeRequest r = request(" HI ");
		r.setVersion("draft");

		NoticeMessageView view = service.getMessage(r);

		assertEquals("DRAFT", view.getVersion());
		assertEquals(DRAFT_ID, view.getNoticeVersionId());
		assertEquals(2, view.getVersionNo());
		assertEquals("hi", view.getLanguageCode());
		assertEquals("HI", view.getLanguageName());
		assertEquals("Body hi", view.getBody());
		assertEquals("D", view.getDataItems());
		assertEquals("R", view.getRetention());
		assertEquals("Rc", view.getRecipients());
		assertEquals("W", view.getWithdrawalInfo());
		assertEquals("G", view.getGrievanceInfo());
		assertEquals("Declaration hi", view.getDeclaration());
		assertEquals("Guardian", view.getRepresentativeDeclaration());
		assertEquals("H", view.getHelplineScript());
		assertEquals("a", view.getAudioRef());
		assertEquals("b", view.getDeclarationAudioRef());
		assertEquals("c", view.getRepresentativeDeclarationAudioRef());
		assertEquals("hash", view.getTextHash());
		assertFalse(view.getMachineTranslated());
		assertEquals("editor", view.getModifiedBy());
	}

	@Test
	void aLanguageWithoutAMessageGivesOnlyTheIdentifyingFields() {
		ConsentNoticeTranslation removed = row(PUBLISHED_ID, "ur");
		removed.setDeleted(true);
		NoticeFixtures.stubRows(translationRepository, removed);
		ConsentNoticeRequest r = request("ur");
		r.setVersion("PUBLISHED");

		NoticeMessageView view = service.getMessage(r);

		assertEquals("PUBLISHED", view.getVersion());
		assertEquals("Urdu", view.getLanguageName());
		assertNull(view.getBody());
		assertNull(view.getMachineTranslated());
	}

	@Test
	void theCreatorIsShownWhenTheMessageWasNeverModified() {
		NoticeFixtures.stubRows(translationRepository, row(DRAFT_ID, "en"));
		ConsentNoticeRequest r = request("en");
		r.setVersion("DRAFT");

		assertEquals("seed", service.getMessage(r).getModifiedBy());
	}

	@Test
	void getMessageRefusesABadVersionLanguageOrAMissingVersion() {
		ConsentNoticeRequest r = request("hi");
		assertTrue(refusal(() -> service.getMessage(r)).contains("DRAFT or PUBLISHED"));
		r.setVersion("RETIRED");
		assertTrue(refusal(() -> service.getMessage(r)).contains("DRAFT or PUBLISHED"));
		r.setVersion("DRAFT");
		r.setLanguageCode("hindi");
		assertTrue(refusal(() -> service.getMessage(r)).contains("languageCode"));
		r.setLanguageCode(null);
		assertTrue(refusal(() -> service.getMessage(r)).contains("languageCode"));
		r.setLanguageCode("ta");
		assertTrue(refusal(() -> service.getMessage(r)).contains("not an active consent language"));
		r.setLanguageCode("hi");
		r.setContext("REVISIT");
		assertEquals("This project has no draft REVISIT message", refusal(() -> service.getMessage(r)));
		assertTrue(refusal(() -> service.getMessage(null)).contains("required"));
	}

	// ---- save

	@Test
	void savesANewLanguageIntoTheDraftWithAVersionTwoHash() {
		NoticeFixtures.stubRows(translationRepository, row(DRAFT_ID, "en"));

		NoticeMessageView view = service.saveMessage(message("hi"));

		ArgumentCaptor<ConsentNoticeTranslation> captor = ArgumentCaptor.forClass(ConsentNoticeTranslation.class);
		verify(translationRepository).save(captor.capture());
		ConsentNoticeTranslation saved = captor.getValue();
		assertEquals(DRAFT_ID, saved.getNoticeVersionId());
		assertEquals("hi", saved.getLanguageCode());
		assertEquals("Hindi", saved.getLanguageName());
		assertEquals("Hindi body", saved.getBody());
		assertNull(saved.getRetention());
		assertEquals("Script", saved.getHelplineScript());
		assertEquals("admin", saved.getCreatedBy());
		assertFalse(saved.getMachineTranslated());
		assertEquals(2, saved.getTextHashVersion());
		assertEquals(NoticeTextHash.sha256Hex("Hindi body\nItems\nHindi declaration".getBytes()), saved.getTextHash());
		assertEquals("DRAFT", view.getVersion());
		assertEquals("Hindi body", view.getBody());
	}

	@Test
	void updatesTheDraftRowInPlaceAndKeepsItsRecordings() {
		ConsentNoticeTranslation english = row(DRAFT_ID, "en");
		english.setRepresentativeDeclaration("Guardian");
		ConsentNoticeTranslation hindi = row(DRAFT_ID, "hi");
		hindi.setMachineTranslated(true);
		hindi.setSourceVersion(1);
		hindi.setAudioRef("11/hi-message-abc.mp3");
		NoticeFixtures.stubRows(translationRepository, english, hindi);
		ConsentNoticeRequest r = message("hi");
		r.setRepresentativeDeclaration("Hindi guardian");

		service.saveMessage(r);

		assertEquals("admin", hindi.getModifiedBy());
		assertEquals("seed", hindi.getCreatedBy());
		assertFalse(hindi.getMachineTranslated());
		assertNull(hindi.getSourceVersion());
		assertEquals("Hindi guardian", hindi.getRepresentativeDeclaration());
		assertEquals("11/hi-message-abc.mp3", hindi.getAudioRef());
	}

	@Test
	void aRemovedRowIsRestoredWithoutItsOldRecordings() {
		ConsentNoticeTranslation hindi = row(DRAFT_ID, "hi");
		hindi.setDeleted(true);
		hindi.setAudioRef("11/hi-message-abc.mp3");
		hindi.setDeclarationAudioSha256("f".repeat(64));
		NoticeFixtures.stubRows(translationRepository, row(DRAFT_ID, "en"), hindi);

		service.saveMessage(message("hi"));

		assertFalse(hindi.getDeleted());
		assertNull(hindi.getAudioRef());
		assertNull(hindi.getDeclarationAudioSha256());
	}

	@Test
	void saveRefusesEnglishAMissingUserAndInvalidText() {
		assertTrue(refusal(() -> service.saveMessage(message("en"))).contains("saveDraft"));
		assertTrue(refusal(() -> service.saveMessage(null)).contains("required"));
		ConsentNoticeRequest noUser = message("hi");
		noUser.setCreatedBy(null);
		assertTrue(refusal(() -> service.saveMessage(noUser)).contains("createdBy"));
		noUser.setCreatedBy("u".repeat(51));
		assertTrue(refusal(() -> service.saveMessage(noUser)).contains("createdBy"));
		List<Consumer<ConsentNoticeRequest>> invalid = List.of(r -> r.setBody(null), r -> r.setBody(" "),
				r -> r.setBody("b".repeat(20001)), r -> r.setDeclaration(null), r -> r.setDeclaration(" "),
				r -> r.setGrievanceInfo("g".repeat(4001)), r -> r.setHelplineScript("h".repeat(4001)));
		for (Consumer<ConsentNoticeRequest> change : invalid) {
			ConsentNoticeRequest r = message("hi");
			change.accept(r);
			refusal(() -> service.saveMessage(r));
		}
		verify(translationRepository, never()).save(any());
	}

	@Test
	void saveNeedsTheEnglishDraftAndItsGuardianMessage() {
		ConsentNoticeRequest revisit = message("hi");
		revisit.setContext("REVISIT");
		assertTrue(refusal(() -> service.saveMessage(revisit)).startsWith("Save the English message first"));

		assertEquals("Save the English message first", refusal(() -> service.saveMessage(message("hi"))));

		ConsentNoticeTranslation english = row(DRAFT_ID, "en");
		english.setRepresentativeDeclaration("Guardian");
		NoticeFixtures.stubRows(translationRepository, english);
		assertTrue(refusal(() -> service.saveMessage(message("hi"))).contains("representativeDeclaration"));
		verify(translationRepository, never()).save(any());
	}

	@Test
	void aConcurrentInsertIsReportedAsReload() {
		NoticeFixtures.stubRows(translationRepository, row(DRAFT_ID, "en"));
		when(translationRepository.save(any(ConsentNoticeTranslation.class)))
				.thenThrow(new DataIntegrityViolationException("dup"));

		assertTrue(refusal(() -> service.saveMessage(message("ur"))).contains("reload"));
	}

	// ---- hash

	@Test
	void theVersionTwoHashCoversTheDeclarationsAndSkipsEmptySections() {
		ConsentNoticeTranslation t = new ConsentNoticeTranslation();
		t.setBody("B");
		t.setRecipients("R");
		t.setDeclaration("D");
		t.setRepresentativeDeclaration("G");

		NoticeTextHash.apply(t);

		assertEquals(NoticeTextHash.sha256Hex("B\nR\nD\nG".getBytes()), t.getTextHash());
		assertEquals(NoticeTextHash.VERSION, t.getTextHashVersion());
		assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
				NoticeTextHash.sha256Hex(new byte[0]));
	}
}
