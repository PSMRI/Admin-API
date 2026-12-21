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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentLanguageView;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeMessageView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView.LangStatus;
import com.iemr.admin.data.consentnotice.NoticeMessagesView.LanguageStatusView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView.VersionView;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/**
 * Consent messages in {@code db_identity.cm_notice_translation}. A message is written only into the project's DRAFT
 * notice version (created by Consent-API A7 with the English text) and updated in place while it is a draft; a
 * published version is never changed. The draft is locked while a message is saved, so it cannot be published
 * half-way. Text is never logged.
 */
@Service
public class ConsentNoticeServiceImpl implements ConsentNoticeService {

	private static final Set<String> VERSIONS = Set.of(ConsentNotice.DRAFT, ConsentNotice.PUBLISHED);

	private final ConsentNoticeSupport support;

	private final ConsentNoticeTranslationRepository translationRepository;

	public ConsentNoticeServiceImpl(ConsentNoticeSupport support,
			ConsentNoticeTranslationRepository translationRepository) {
		this.support = support;
		this.translationRepository = translationRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public List<ConsentLanguageView> getLanguages() {
		return support.activeLanguages().stream()
				.map(l -> new ConsentLanguageView(l.getLanguageCode(), l.getLanguageName(), l.getNativeName(),
						l.getScript(), l.getTextDirection(), Boolean.TRUE.equals(l.getMandatory()),
						l.getDisplayRank()))
				.toList();
	}

	@Override
	@Transactional(readOnly = true)
	public NoticeMessagesView getMessages(ConsentNoticeRequest request) {
		ConsentNoticeRequest r = NoticeMessageRules.required(request);
		int projectId = ConsentNoticeSupport.projectId(r.getProjectId());
		String context = ConsentNoticeSupport.context(r.getContext());
		ConsentNotice draft = support.version(projectId, context, ConsentNotice.DRAFT).orElse(null);
		ConsentNotice published = support.version(projectId, context, ConsentNotice.PUBLISHED).orElse(null);
		List<Long> ids = new ArrayList<>();
		if (draft != null) {
			ids.add(draft.getNoticeVersionId());
		}
		if (published != null) {
			ids.add(published.getNoticeVersionId());
		}
		List<ConsentNoticeTranslation> rows = ids.isEmpty() ? List.of()
				: translationRepository.findByNoticeVersionIdInAndDeletedFalse(ids);
		Map<String, ConsentNoticeTranslation> draftRows = rowsOf(rows, draft);
		Map<String, ConsentNoticeTranslation> publishedRows = rowsOf(rows, published);
		List<LanguageStatusView> languages = support.activeLanguages().stream()
				.map(l -> new LanguageStatusView(l.getLanguageCode(), l.getLanguageName(),
						status(draftRows.get(l.getLanguageCode())), status(publishedRows.get(l.getLanguageCode()))))
				.toList();
		return new NoticeMessagesView(projectId, context, versionView(draft), versionView(published), languages);
	}

	@Override
	@Transactional(readOnly = true)
	public NoticeMessageView getMessage(ConsentNoticeRequest request) {
		ConsentNoticeRequest r = NoticeMessageRules.required(request);
		int projectId = ConsentNoticeSupport.projectId(r.getProjectId());
		String context = ConsentNoticeSupport.context(r.getContext());
		ConsentLanguage language = support.language(r.getLanguageCode());
		String version = r.getVersion() == null ? "" : r.getVersion().trim().toUpperCase(Locale.ROOT);
		if (!VERSIONS.contains(version)) {
			throw new ConsentNoticeException("version is DRAFT or PUBLISHED");
		}
		ConsentNotice notice = support.version(projectId, context, version)
				.orElseThrow(() -> new ConsentNoticeException(
						"This project has no " + version.toLowerCase(Locale.ROOT) + " " + context
								+ " message"));
		return NoticeMessageRules.view(projectId, notice, language,
				support.row(notice.getNoticeVersionId(), language.getLanguageCode()).orElse(null));
	}

	@Override
	@Transactional
	public NoticeMessageView saveMessage(ConsentNoticeRequest request) {
		ConsentNoticeRequest r = NoticeMessageRules.required(request);
		int projectId = ConsentNoticeSupport.projectId(r.getProjectId());
		String context = ConsentNoticeSupport.context(r.getContext());
		ConsentLanguage language = support.language(r.getLanguageCode());
		if (ConsentNoticeSupport.ENGLISH.equals(language.getLanguageCode())) {
			throw new ConsentNoticeException("The English message is saved with the consent message draft (saveDraft)");
		}
		String user = ConsentNoticeSupport.user(r.getCreatedBy(), "createdBy");
		NoticeMessageRules.validateText(r);
		ConsentNotice draft = support.lockedDraft(projectId, context);
		ConsentNoticeTranslation english = support.englishRow(draft);
		NoticeMessageRules.requireGuardianMessage(english, r);
		ConsentNoticeTranslation row = support.anyRow(draft.getNoticeVersionId(), language.getLanguageCode())
				.orElse(null);
		row = NoticeMessageRules.apply(row, draft, language, r, user);
		try {
			row = translationRepository.save(row);
		} catch (DataIntegrityViolationException e) {
			throw new ConsentNoticeException("The message was saved by someone else at the same time; reload it");
		}
		return NoticeMessageRules.view(projectId, draft, language, row);
	}

	private static Map<String, ConsentNoticeTranslation> rowsOf(List<ConsentNoticeTranslation> rows,
			ConsentNotice notice) {
		if (notice == null) {
			return Map.of();
		}
		return rows.stream().filter(t -> notice.getNoticeVersionId().equals(t.getNoticeVersionId()))
				.collect(Collectors.toMap(ConsentNoticeTranslation::getLanguageCode, Function.identity(), (a, b) -> a));
	}

	private static LangStatus status(ConsentNoticeTranslation t) {
		if (t == null) {
			return null;
		}
		return new LangStatus(has(t.getBody()), has(t.getDeclaration()), has(t.getRepresentativeDeclaration()),
				has(t.getAudioRef()), has(t.getDeclarationAudioRef()), has(t.getRepresentativeDeclarationAudioRef()),
				Boolean.TRUE.equals(t.getMachineTranslated()));
	}

	private static VersionView versionView(ConsentNotice notice) {
		return notice == null ? null : new VersionView(notice.getNoticeVersionId(), notice.getVersionNo());
	}

	private static boolean has(String value) {
		return !ConsentNoticeSupport.isBlank(value);
	}
}
