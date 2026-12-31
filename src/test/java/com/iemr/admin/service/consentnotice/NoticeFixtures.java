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

import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/** Shared test data for the consent message tests: languages en, hi, ur; project 3 with draft 11 and published 10. */
final class NoticeFixtures {

	static final int PROJECT = 3;

	static final String CONTEXT = "REGISTRATION";

	static final long DRAFT_ID = 11L;

	static final long PUBLISHED_ID = 10L;

	static final List<ConsentLanguage> LANGUAGES = List.of(language("en", "English", true, 1),
			language("hi", "Hindi", true, 2), language("ur", "Urdu", null, 23));

	private NoticeFixtures() {
	}

	static ConsentLanguage language(String code, String name, Boolean mandatory, int rank) {
		ConsentLanguage l = new ConsentLanguage();
		l.setLanguageCode(code);
		l.setLanguageName(name);
		l.setNativeName(name + " native");
		l.setScript("Script");
		l.setTextDirection("ur".equals(code) ? "RTL" : "LTR");
		l.setMandatory(mandatory);
		l.setDisplayRank(rank);
		l.setActive(true);
		l.setDeleted(false);
		return l;
	}

	static ConsentNotice notice(long id, int versionNo, String status) {
		ConsentNotice n = new ConsentNotice();
		n.setNoticeVersionId(id);
		n.setNoticeCode("P3-REGISTRATION");
		n.setVersionNo(versionNo);
		n.setContext(CONTEXT);
		n.setStatus(status);
		n.setProjectId(PROJECT);
		n.setDeleted(false);
		return n;
	}

	static ConsentNoticeTranslation row(long noticeVersionId, String language) {
		ConsentNoticeTranslation t = new ConsentNoticeTranslation();
		t.setTranslationId(noticeVersionId * 100);
		t.setNoticeVersionId(noticeVersionId);
		t.setLanguageCode(language);
		t.setLanguageName(language.toUpperCase());
		t.setBody("Body " + language);
		t.setDeclaration("Declaration " + language);
		t.setCreatedBy("seed");
		t.setDeleted(false);
		return t;
	}

	/** Languages from the master mock: en, hi, ur active. */
	static void stubLanguages(ConsentLanguageRepository languages) {
		when(languages.findByActiveTrueAndDeletedFalseOrderByDisplayRankAsc()).thenReturn(LANGUAGES);
		when(languages.findByLanguageCodeInAndActiveTrueAndDeletedFalse(anyCollection())).thenAnswer(i -> {
			List<ConsentLanguage> found = new ArrayList<>();
			for (Object code : (Collection<?>) i.getArgument(0)) {
				LANGUAGES.stream().filter(l -> l.getLanguageCode().equals(code)).forEach(found::add);
			}
			return found;
		});
	}

	/** Project 3 has a draft (11, version 2) and a published version (10, version 1). */
	static void stubVersions(ConsentNoticeRepository notices) {
		ConsentNotice draft = notice(DRAFT_ID, 2, ConsentNotice.DRAFT);
		ConsentNotice published = notice(PUBLISHED_ID, 1, ConsentNotice.PUBLISHED);
		when(notices.findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(PROJECT, CONTEXT,
				ConsentNotice.DRAFT)).thenReturn(Optional.of(draft));
		when(notices.findTopByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(PROJECT, CONTEXT,
				ConsentNotice.DRAFT)).thenReturn(Optional.of(draft));
		when(notices.findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(PROJECT, CONTEXT,
				ConsentNotice.PUBLISHED)).thenReturn(Optional.of(published));
	}

	/** Rows found by version and language. */
	static void stubRows(ConsentNoticeTranslationRepository translations, ConsentNoticeTranslation... rows) {
		for (ConsentNoticeTranslation row : rows) {
			when(translations.findByNoticeVersionIdAndLanguageCode(row.getNoticeVersionId(), row.getLanguageCode()))
					.thenReturn(Optional.of(row));
		}
	}
}
