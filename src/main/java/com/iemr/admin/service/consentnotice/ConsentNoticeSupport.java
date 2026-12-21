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

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeRepository;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/**
 * Checks and look-ups shared by the consent message and recording services: project, context, language, user, and the
 * project's draft and published notice versions.
 */
@Component
public class ConsentNoticeSupport {

	/** English: its text is saved through Consent-API A7 ({@code saveDraft}), which creates the draft. */
	public static final String ENGLISH = "en";

	private static final Set<String> CONTEXTS = Set.of("REGISTRATION", "REVISIT");

	private static final Pattern LANGUAGE_CODE = Pattern.compile("^[a-z]{2,3}$");

	private static final int USER_MAX = 50;

	private final ConsentLanguageRepository languageRepository;

	private final ConsentNoticeRepository noticeRepository;

	private final ConsentNoticeTranslationRepository translationRepository;

	public ConsentNoticeSupport(ConsentLanguageRepository languageRepository, ConsentNoticeRepository noticeRepository,
			ConsentNoticeTranslationRepository translationRepository) {
		this.languageRepository = languageRepository;
		this.noticeRepository = noticeRepository;
		this.translationRepository = translationRepository;
	}

	static int projectId(Integer projectId) {
		if (projectId == null || projectId <= 0) {
			throw new ConsentNoticeException("projectId is required and must be more than 0");
		}
		return projectId;
	}

	static String context(String context) {
		String value = context == null ? "" : context.trim().toUpperCase(Locale.ROOT);
		if (!CONTEXTS.contains(value)) {
			throw new ConsentNoticeException("context is REGISTRATION or REVISIT");
		}
		return value;
	}

	static String user(String user, String field) {
		if (isBlank(user) || user.trim().length() > USER_MAX) {
			throw new ConsentNoticeException(field + " is required, at most " + USER_MAX + " characters");
		}
		return user.trim();
	}

	static boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	/** An active language of the master; refuses unknown or inactive codes. */
	ConsentLanguage language(String languageCode) {
		String code = languageCode == null ? "" : languageCode.trim().toLowerCase(Locale.ROOT);
		if (!LANGUAGE_CODE.matcher(code).matches()) {
			throw new ConsentNoticeException("languageCode is required: a consent language code such as hi or kok");
		}
		List<ConsentLanguage> found = languageRepository.findByLanguageCodeInAndActiveTrueAndDeletedFalse(Set.of(code));
		if (found.isEmpty()) {
			throw new ConsentNoticeException("Language " + code + " is not an active consent language");
		}
		return found.get(0);
	}

	/** Every active language, English and Hindi first. */
	List<ConsentLanguage> activeLanguages() {
		return languageRepository.findByActiveTrueAndDeletedFalseOrderByDisplayRankAsc();
	}

	/** The project's draft for a context, locked until the transaction ends; refuses when there is none. */
	ConsentNotice lockedDraft(int projectId, String context) {
		return noticeRepository
				.findTopByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(projectId, context,
						ConsentNotice.DRAFT)
				.orElseThrow(() -> new ConsentNoticeException(
						"Save the English message first: this project has no draft " + context + " message"));
	}

	/** The project's version in {@code status} ({@code DRAFT} or {@code PUBLISHED}) for a context. */
	Optional<ConsentNotice> version(int projectId, String context, String status) {
		return noticeRepository.findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(projectId,
				context, status);
	}

	/** The row of a version and language, removed rows included. */
	Optional<ConsentNoticeTranslation> anyRow(Long noticeVersionId, String languageCode) {
		return translationRepository.findByNoticeVersionIdAndLanguageCode(noticeVersionId, languageCode);
	}

	/** The English row of a draft; refuses when there is none. */
	ConsentNoticeTranslation englishRow(ConsentNotice draft) {
		return row(draft.getNoticeVersionId(), ENGLISH)
				.orElseThrow(() -> new ConsentNoticeException("Save the English message first"));
	}

	/** The current row of a version and language. */
	Optional<ConsentNoticeTranslation> row(Long noticeVersionId, String languageCode) {
		return anyRow(noticeVersionId, languageCode).filter(t -> !Boolean.TRUE.equals(t.getDeleted()));
	}
}
