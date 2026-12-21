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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeAudioType;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeMessageView;

/**
 * The text rules of a consent message, shared by {@code saveMessage} and {@code saveLanguage}: required fields and
 * lengths (as Consent-API A7), the guardian message rule, applying the text to a row, and the message view.
 */
final class NoticeMessageRules {

	static final int BODY_MAX = 20000;

	static final int SECTION_MAX = 4000;

	private NoticeMessageRules() {
	}

	/** {@code true} when the request carries any text field (refused for English in {@code saveLanguage}). */
	static boolean hasAnyText(ConsentNoticeRequest r) {
		return Stream.of(r.getBody(), r.getDataItems(), r.getRetention(), r.getRecipients(), r.getWithdrawalInfo(),
				r.getGrievanceInfo(), r.getDeclaration(), r.getRepresentativeDeclaration(), r.getHelplineScript())
				.anyMatch(v -> v != null);
	}

	/** The guardian message is required when the English draft has one. */
	static void requireGuardianMessage(ConsentNoticeTranslation english, ConsentNoticeRequest r) {
		if (!ConsentNoticeSupport.isBlank(english.getRepresentativeDeclaration())
				&& ConsentNoticeSupport.isBlank(r.getRepresentativeDeclaration())) {
			throw new ConsentNoticeException(
					"representativeDeclaration (guardian message) is required: the English message has one");
		}
	}

	static ConsentNoticeRequest required(ConsentNoticeRequest request) {
		if (request == null) {
			throw new ConsentNoticeException("projectId and context are required");
		}
		return request;
	}

	static void validateText(ConsentNoticeRequest r) {
		if (ConsentNoticeSupport.isBlank(r.getBody()) || r.getBody().trim().length() > BODY_MAX) {
			throw new ConsentNoticeException("body (consent message) is required, at most " + BODY_MAX + " characters");
		}
		if (ConsentNoticeSupport.isBlank(r.getDeclaration())) {
			throw new ConsentNoticeException("declaration (patient declaration) is required");
		}
		Map<String, String> sections = new LinkedHashMap<>();
		sections.put("dataItems", r.getDataItems());
		sections.put("retention", r.getRetention());
		sections.put("recipients", r.getRecipients());
		sections.put("withdrawalInfo", r.getWithdrawalInfo());
		sections.put("grievanceInfo", r.getGrievanceInfo());
		sections.put("declaration", r.getDeclaration());
		sections.put("representativeDeclaration", r.getRepresentativeDeclaration());
		sections.put("helplineScript", r.getHelplineScript());
		sections.forEach((field, value) -> {
			if (value != null && value.trim().length() > SECTION_MAX) {
				throw new ConsentNoticeException(field + " is at most " + SECTION_MAX + " characters");
			}
		});
	}

	/** A new row, a restored removed row, or the current row, with the request's text and a version 2 hash. */
	static ConsentNoticeTranslation apply(ConsentNoticeTranslation existing, ConsentNotice draft,
			ConsentLanguage language, ConsentNoticeRequest r, String user) {
		ConsentNoticeTranslation row = existing;
		if (row == null) {
			row = new ConsentNoticeTranslation();
			row.setNoticeVersionId(draft.getNoticeVersionId());
			row.setLanguageCode(language.getLanguageCode());
			row.setCreatedBy(user);
		} else {
			if (Boolean.TRUE.equals(row.getDeleted())) {
				for (ConsentNoticeAudioType type : ConsentNoticeAudioType.values()) {
					type.set(row, null, null);
				}
			}
			row.setModifiedBy(user);
		}
		row.setDeleted(false);
		row.setLanguageName(language.getLanguageName());
		row.setBody(trimToNull(r.getBody()));
		row.setDataItems(trimToNull(r.getDataItems()));
		row.setRetention(trimToNull(r.getRetention()));
		row.setRecipients(trimToNull(r.getRecipients()));
		row.setWithdrawalInfo(trimToNull(r.getWithdrawalInfo()));
		row.setGrievanceInfo(trimToNull(r.getGrievanceInfo()));
		row.setDeclaration(trimToNull(r.getDeclaration()));
		row.setRepresentativeDeclaration(trimToNull(r.getRepresentativeDeclaration()));
		row.setHelplineScript(trimToNull(r.getHelplineScript()));
		row.setMachineTranslated(false);
		row.setSourceVersion(null);
		NoticeTextHash.apply(row);
		return row;
	}

	static NoticeMessageView view(int projectId, ConsentNotice notice, ConsentLanguage language,
			ConsentNoticeTranslation t) {
		NoticeMessageView v = new NoticeMessageView();
		v.setProjectId(projectId);
		v.setContext(notice.getContext());
		v.setVersion(notice.getStatus());
		v.setNoticeVersionId(notice.getNoticeVersionId());
		v.setVersionNo(notice.getVersionNo());
		v.setLanguageCode(language.getLanguageCode());
		v.setLanguageName(t == null ? language.getLanguageName() : t.getLanguageName());
		if (t != null) {
			v.setBody(t.getBody());
			v.setDataItems(t.getDataItems());
			v.setRetention(t.getRetention());
			v.setRecipients(t.getRecipients());
			v.setWithdrawalInfo(t.getWithdrawalInfo());
			v.setGrievanceInfo(t.getGrievanceInfo());
			v.setDeclaration(t.getDeclaration());
			v.setRepresentativeDeclaration(t.getRepresentativeDeclaration());
			v.setHelplineScript(t.getHelplineScript());
			v.setAudioRef(t.getAudioRef());
			v.setDeclarationAudioRef(t.getDeclarationAudioRef());
			v.setRepresentativeDeclarationAudioRef(t.getRepresentativeDeclarationAudioRef());
			v.setAudioSha256(t.getAudioSha256());
			v.setDeclarationAudioSha256(t.getDeclarationAudioSha256());
			v.setRepresentativeDeclarationAudioSha256(t.getRepresentativeDeclarationAudioSha256());
			v.setTextHash(t.getTextHash());
			v.setMachineTranslated(Boolean.TRUE.equals(t.getMachineTranslated()));
			v.setModifiedBy(t.getModifiedBy() == null ? t.getCreatedBy() : t.getModifiedBy());
			v.setLastModDate(t.getLastModDate());
		}
		return v;
	}

	static String trimToNull(String value) {
		return ConsentNoticeSupport.isBlank(value) ? null : value.trim();
	}
}
