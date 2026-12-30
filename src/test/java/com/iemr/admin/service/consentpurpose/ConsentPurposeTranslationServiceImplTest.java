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
package com.iemr.admin.service.consentpurpose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentpurpose.ConsentPurpose;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslation;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationView;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeRepository;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeTranslationRepository;

/** Unit tests for {@link ConsentPurposeTranslationServiceImpl}: validation, upsert per language and copying. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsentPurposeTranslationServiceImplTest {

	@Mock
	private ConsentPurposeRepository purposeRepository;

	@Mock
	private ConsentPurposeTranslationRepository translationRepository;

	@Mock
	private ConsentLanguageRepository languageRepository;

	@InjectMocks
	private ConsentPurposeTranslationServiceImpl service;

	private final ConsentPurpose latest = purpose();

	@BeforeEach
	void setUp() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(latest));
		when(purposeRepository.findTopByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(latest));
		when(languageRepository.findByLanguageCodeInAndActiveTrueAndDeletedFalse(anyCollection())).thenAnswer(i -> {
			List<ConsentLanguage> found = new ArrayList<>();
			for (Object code : (Collection<?>) i.getArgument(0)) {
				if (List.of("hi", "ta", "kok").contains(code)) {
					ConsentLanguage l = new ConsentLanguage();
					l.setLanguageCode((String) code);
					found.add(l);
				}
			}
			return found;
		});
	}

	private static ConsentPurpose purpose() {
		ConsentPurpose p = new ConsentPurpose();
		p.setPurposeId(7L);
		p.setPurposeCode("P-TELE");
		p.setVersion(2);
		return p;
	}

	private static ConsentPurposeTranslation row(String language, String name, boolean deleted) {
		ConsentPurposeTranslation t = new ConsentPurposeTranslation();
		t.setPurposeId(7L);
		t.setPurposeCode("P-TELE");
		t.setLanguageCode(language);
		t.setName(name);
		t.setDeleted(deleted);
		return t;
	}

	private static ConsentPurposeTranslationRequest request(ConsentPurposeTranslationView... items) {
		ConsentPurposeTranslationRequest r = new ConsentPurposeTranslationRequest();
		r.setPurposeCode("P-TELE");
		r.setCreatedBy("admin");
		r.setTranslations(Arrays.asList(items));
		return r;
	}

	private static ConsentPurposeTranslationView item(String language, String name, String description) {
		return new ConsentPurposeTranslationView(language, name, description);
	}

	private String refusal(Runnable call) {
		return assertThrows(ConsentPurposeException.class, call::run).getMessage();
	}

	@SuppressWarnings("unchecked")
	private List<ConsentPurposeTranslation> saved() {
		ArgumentCaptor<List<ConsentPurposeTranslation>> captor = ArgumentCaptor.forClass(List.class);
		verify(translationRepository).saveAll(captor.capture());
		return captor.getValue();
	}

	@Test
	void getsTheTranslationsOfTheLatestVersionByLanguage() {
		when(translationRepository.findByPurposeIdAndDeletedFalse(7L))
				.thenReturn(List.of(row("ta", "Tamil name", false), row("hi", "Hindi name", false)));

		List<ConsentPurposeTranslationView> views = service.getTranslations(" P-TELE ");

		assertEquals(List.of("hi", "ta"), views.stream().map(ConsentPurposeTranslationView::getLanguageCode).toList());
		assertEquals("Hindi name", views.get(0).getName());
	}

	@Test
	void getRefusesAnUnknownOrInvalidCode() {
		when(purposeRepository.findTopByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-X")).thenReturn(Optional.empty());

		assertTrue(refusal(() -> service.getTranslations("P-X")).contains("does not exist"));
		assertTrue(refusal(() -> service.getTranslations(null)).contains("purposeCode"));
	}

	@Test
	void savesNewLanguagesUpdatesAndRestoresExistingOnesAndKeepsTheOthers() {
		ConsentPurposeTranslation hindi = row("hi", "Old", false);
		ConsentPurposeTranslation tamil = row("ta", "Removed", true);
		ConsentPurposeTranslation konkani = row("kok", "Kept", false);
		when(translationRepository.findByPurposeId(7L)).thenReturn(List.of(hindi, tamil, konkani));

		List<ConsentPurposeTranslationView> views = service.saveTranslations(request(item(" HI ", " New ", "  "),
				item("ta", "Tamil", " Desc ")));

		assertEquals("New", hindi.getName());
		assertNull(hindi.getDescription());
		assertEquals("admin", hindi.getModifiedBy());
		assertFalse(tamil.getDeleted());
		assertEquals("Desc", tamil.getDescription());
		assertEquals(2, saved().size());
		assertEquals(List.of("hi", "kok", "ta"),
				views.stream().map(ConsentPurposeTranslationView::getLanguageCode).toList());
	}

	@Test
	void aNewLanguageIsAddedForTheLatestVersion() {
		when(translationRepository.findByPurposeId(7L)).thenReturn(List.of());

		service.saveTranslations(request(item("kok", "Konkani", null)));

		ConsentPurposeTranslation row = saved().get(0);
		assertEquals(7L, row.getPurposeId());
		assertEquals("P-TELE", row.getPurposeCode());
		assertEquals("kok", row.getLanguageCode());
		assertEquals("admin", row.getCreatedBy());
	}

	@Test
	void saveRefusesInvalidRequests() {
		assertTrue(refusal(() -> service.saveTranslations(null)).contains("required"));
		ConsentPurposeTranslationRequest noUser = request(item("hi", "x", null));
		noUser.setCreatedBy(" ");
		assertTrue(refusal(() -> service.saveTranslations(noUser)).contains("createdBy"));
		ConsentPurposeTranslationRequest none = request();
		assertTrue(refusal(() -> service.saveTranslations(none)).contains("At least one"));
		none.setTranslations(null);
		assertTrue(refusal(() -> service.saveTranslations(none)).contains("At least one"));
		assertTrue(refusal(() -> service.saveTranslations(request((ConsentPurposeTranslationView) null)))
				.contains("languageCode"));
		assertTrue(refusal(() -> service.saveTranslations(request(item(null, "x", null)))).contains("languageCode"));
		assertTrue(refusal(() -> service.saveTranslations(request(item(" ", "x", null)))).contains("languageCode"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("en", "x", null)))).contains("English"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("hi", "x", null), item("HI", "y", null))))
				.contains("more than once"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("hi", null, null)))).contains("name"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("hi", " ", null)))).contains("name"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("hi", "x".repeat(201), null))))
				.contains("name"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("hi", "x", "d".repeat(65536)))))
				.contains("too long"));
		assertEquals("Not an active consent language: xx, zz",
				refusal(() -> service.saveTranslations(request(item("zz", "x", null), item("xx", "y", null)))));
		verify(translationRepository, never()).saveAll(anyList());
	}

	@Test
	void saveRefusesAnUnknownPurposeAndReportsAConcurrentInsert() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-X"))
				.thenReturn(Optional.empty());
		ConsentPurposeTranslationRequest unknown = request(item("hi", "x", null));
		unknown.setPurposeCode("P-X");
		assertTrue(refusal(() -> service.saveTranslations(unknown)).contains("does not exist"));

		when(translationRepository.findByPurposeId(7L)).thenReturn(List.of());
		when(translationRepository.saveAll(anyList())).thenThrow(new DataIntegrityViolationException("dup"));
		assertTrue(refusal(() -> service.saveTranslations(request(item("hi", "x", null)))).contains("reload"));
	}

	@Test
	void copiesTheTranslationsToANewVersion() {
		ConsentPurposeTranslation hindi = row("hi", "Hindi", false);
		hindi.setDescription("D");
		when(translationRepository.findByPurposeIdAndDeletedFalse(7L)).thenReturn(List.of(hindi));
		ConsentPurpose v3 = purpose();
		v3.setPurposeId(8L);
		v3.setVersion(3);

		service.copyTranslations(7L, v3, "editor");

		ConsentPurposeTranslation copy = saved().get(0);
		assertEquals(8L, copy.getPurposeId());
		assertEquals("hi", copy.getLanguageCode());
		assertEquals("Hindi", copy.getName());
		assertEquals("D", copy.getDescription());
		assertEquals("editor", copy.getCreatedBy());
	}

	@Test
	void nothingToCopyWritesNothing() {
		when(translationRepository.findByPurposeIdAndDeletedFalse(7L)).thenReturn(List.of());

		service.copyTranslations(7L, purpose(), "editor");

		verify(translationRepository, never()).saveAll(anyList());
	}
}
