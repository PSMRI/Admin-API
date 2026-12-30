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

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeAudioType;
import com.iemr.admin.data.consentnotice.ConsentNoticeLanguageRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeMessageView;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;
import com.iemr.admin.service.consentnotice.NoticeAudioFiles.CheckedAudio;

/**
 * One language of the project's draft in one transaction: everything is checked first (text as {@code saveMessage},
 * every file as {@code uploadAudio}, and that each recording's text exists after the text is applied), then the new
 * files are written and the row is saved once. If anything fails, the new files are deleted and the row is left as it
 * was; replaced or removed files are deleted only after commit. Recordings not sent stay as they are. English text is
 * saved only through the Consent-API save-draft call, so for {@code en} only recordings are saved here.
 */
@Service
public class ConsentNoticeLanguageServiceImpl implements ConsentNoticeLanguageService {

	private final ConsentNoticeSupport support;

	private final ConsentNoticeTranslationRepository translationRepository;

	private final NoticeAudioFiles files;

	public ConsentNoticeLanguageServiceImpl(ConsentNoticeSupport support,
			ConsentNoticeTranslationRepository translationRepository, NoticeAudioFiles files) {
		this.support = support;
		this.translationRepository = translationRepository;
		this.files = files;
	}

	@Override
	@Transactional
	public NoticeMessageView saveLanguage(ConsentNoticeLanguageRequest request) {
		if (request == null || request.getMessage() == null) {
			throw new ConsentNoticeException("message is required: projectId, context, languageCode and createdBy");
		}
		ConsentNoticeRequest r = request.getMessage();
		int projectId = ConsentNoticeSupport.projectId(r.getProjectId());
		String context = ConsentNoticeSupport.context(r.getContext());
		ConsentLanguage language = support.language(r.getLanguageCode());
		String user = ConsentNoticeSupport.user(r.getCreatedBy(), "createdBy");
		boolean english = ConsentNoticeSupport.ENGLISH.equals(language.getLanguageCode());
		if (english && NoticeMessageRules.hasAnyText(r)) {
			throw new ConsentNoticeException(
					"The English text is saved with the consent message draft (saveDraft); send only recordings for en");
		}
		if (!english) {
			NoticeMessageRules.validateText(r);
		}
		Map<ConsentNoticeAudioType, CheckedAudio> uploads = uploads(request);
		Set<ConsentNoticeAudioType> removals = removals(request.getRemoveAudio(), uploads.keySet());
		if (english && uploads.isEmpty() && removals.isEmpty()) {
			throw new ConsentNoticeException("Nothing to save: send a recording or removeAudio for en");
		}
		ConsentNotice draft = support.lockedDraft(projectId, context);
		ConsentNoticeTranslation row = textRow(draft, language, r, user, english);
		uploads.keySet().forEach(type -> NoticeAudioFiles.requireText(row, language, type));
		Map<ConsentNoticeAudioType, String> previous = new EnumMap<>(ConsentNoticeAudioType.class);
		uploads.keySet().forEach(type -> previous.put(type, type.ref(row)));
		removals.forEach(type -> previous.put(type, type.ref(row)));
		Map<ConsentNoticeAudioType, String> written = writeAll(draft, language, uploads, previous);
		written.forEach((type, ref) -> type.set(row, ref, uploads.get(type).sha256()));
		removals.forEach(type -> type.set(row, null, null));
		ConsentNoticeTranslation saved = save(row, draft, written, previous);
		NoticeAudioFiles.afterCompletion(
				() -> previous.forEach((type, old) -> files.deleteReplaced(draft, old, type.ref(saved))),
				() -> discard(draft, written, previous));
		return NoticeMessageRules.view(projectId, draft, language, saved);
	}

	/** The row with the request's text applied (other languages), or the English row as it is. */
	private ConsentNoticeTranslation textRow(ConsentNotice draft, ConsentLanguage language, ConsentNoticeRequest r,
			String user, boolean english) {
		ConsentNoticeTranslation englishRow = support.englishRow(draft);
		if (english) {
			englishRow.setModifiedBy(user);
			return englishRow;
		}
		NoticeMessageRules.requireGuardianMessage(englishRow, r);
		ConsentNoticeTranslation existing = support.anyRow(draft.getNoticeVersionId(), language.getLanguageCode())
				.orElse(null);
		return NoticeMessageRules.apply(existing, draft, language, r, user);
	}

	/** The recordings sent, each checked; a SHA-256 without its file is refused. */
	private Map<ConsentNoticeAudioType, CheckedAudio> uploads(ConsentNoticeLanguageRequest request) {
		Map<ConsentNoticeAudioType, CheckedAudio> uploads = new EnumMap<>(ConsentNoticeAudioType.class);
		upload(uploads, ConsentNoticeAudioType.MESSAGE, request.getMessageAudio(), request.getMessageAudioSha256(),
				"messageAudio");
		upload(uploads, ConsentNoticeAudioType.DECLARATION, request.getDeclarationAudio(),
				request.getDeclarationAudioSha256(), "declarationAudio");
		upload(uploads, ConsentNoticeAudioType.GUARDIAN, request.getGuardianAudio(), request.getGuardianAudioSha256(),
				"guardianAudio");
		return uploads;
	}

	private void upload(Map<ConsentNoticeAudioType, CheckedAudio> uploads, ConsentNoticeAudioType type,
			MultipartFile file, String sha256, String field) {
		if (NoticeAudioFiles.sent(file)) {
			uploads.put(type, files.check(file, sha256, field, field + "Sha256"));
		} else if (!ConsentNoticeSupport.isBlank(sha256)) {
			throw new ConsentNoticeException(field + "Sha256 is sent without " + field);
		}
	}

	private static Set<ConsentNoticeAudioType> removals(String removeAudio, Set<ConsentNoticeAudioType> uploaded) {
		Set<ConsentNoticeAudioType> removals = EnumSet.noneOf(ConsentNoticeAudioType.class);
		if (ConsentNoticeSupport.isBlank(removeAudio)) {
			return removals;
		}
		for (String value : removeAudio.split(",")) {
			if (value.isBlank()) {
				continue;
			}
			ConsentNoticeAudioType type = NoticeAudioFiles.audioType(value);
			if (uploaded.contains(type)) {
				throw new ConsentNoticeException(type + " is both uploaded and in removeAudio");
			}
			removals.add(type);
		}
		return removals;
	}

	/** Writes every new recording; if one fails, the ones already written are deleted. */
	private Map<ConsentNoticeAudioType, String> writeAll(ConsentNotice draft, ConsentLanguage language,
			Map<ConsentNoticeAudioType, CheckedAudio> uploads, Map<ConsentNoticeAudioType, String> previous) {
		Map<ConsentNoticeAudioType, String> written = new EnumMap<>(ConsentNoticeAudioType.class);
		try {
			uploads.forEach((type, audio) -> written.put(type, files.write(draft, language, type, audio)));
		} catch (RuntimeException e) {
			discard(draft, written, previous);
			throw e;
		}
		return written;
	}

	private ConsentNoticeTranslation save(ConsentNoticeTranslation row, ConsentNotice draft,
			Map<ConsentNoticeAudioType, String> written, Map<ConsentNoticeAudioType, String> previous) {
		try {
			return translationRepository.save(row);
		} catch (DataIntegrityViolationException e) {
			discard(draft, written, previous);
			throw new ConsentNoticeException("The message was saved by someone else at the same time; reload it");
		} catch (RuntimeException e) {
			discard(draft, written, previous);
			throw e;
		}
	}

	/** Deletes the files written by this request that the row did not already use. */
	private void discard(ConsentNotice draft, Map<ConsentNoticeAudioType, String> written,
			Map<ConsentNoticeAudioType, String> previous) {
		written.forEach((type, ref) -> files.deleteReplaced(draft, ref, previous.get(type)));
	}
}
