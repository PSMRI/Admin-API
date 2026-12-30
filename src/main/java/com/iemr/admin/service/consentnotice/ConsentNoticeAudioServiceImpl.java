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

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeAudioRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeAudioType;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;
import com.iemr.admin.data.consentnotice.NoticeAudioView;
import com.iemr.admin.repository.consentnotice.ConsentNoticeTranslationRepository;

/**
 * One recording at a time in {@code consent-notice.audio-path}, referenced from {@code cm_notice_translation} (rules in
 * {@link NoticeAudioFiles}). Only the project's draft is changed, and only for a message that has the text being
 * recorded. The file is written before the row is saved; a replaced or removed file is deleted only after the row is
 * committed, and a new file is deleted again if the save rolls back.
 */
@Service
public class ConsentNoticeAudioServiceImpl implements ConsentNoticeAudioService {

	private final ConsentNoticeSupport support;

	private final ConsentNoticeTranslationRepository translationRepository;

	private final NoticeAudioFiles files;

	public ConsentNoticeAudioServiceImpl(ConsentNoticeSupport support,
			ConsentNoticeTranslationRepository translationRepository, NoticeAudioFiles files) {
		this.support = support;
		this.translationRepository = translationRepository;
		this.files = files;
	}

	@Override
	@Transactional
	public NoticeAudioView uploadAudio(ConsentNoticeAudioRequest request) {
		if (request == null) {
			throw new ConsentNoticeException("projectId, context, languageCode, audioType, sha256 and file are required");
		}
		int projectId = ConsentNoticeSupport.projectId(request.getProjectId());
		String context = ConsentNoticeSupport.context(request.getContext());
		ConsentLanguage language = support.language(request.getLanguageCode());
		ConsentNoticeAudioType type = NoticeAudioFiles.audioType(request.getAudioType());
		String user = ConsentNoticeSupport.user(request.getCreatedBy(), "createdBy");
		NoticeAudioFiles.CheckedAudio audio = files.check(request.getFile(), request.getSha256(), "file", "sha256");
		ConsentNotice draft = support.lockedDraft(projectId, context);
		ConsentNoticeTranslation row = support.row(draft.getNoticeVersionId(), language.getLanguageCode())
				.orElseThrow(() -> noMessage(language));
		NoticeAudioFiles.requireText(row, language, type);
		String previous = type.ref(row);
		String audioRef = files.write(draft, language, type, audio);
		type.set(row, audioRef, audio.sha256());
		row.setModifiedBy(user);
		translationRepository.save(row);
		NoticeAudioFiles.afterCompletion(() -> files.deleteReplaced(draft, previous, audioRef),
				() -> files.deleteReplaced(draft, audioRef, previous));
		return new NoticeAudioView(language.getLanguageCode(), type.name(), audioRef, audio.sha256());
	}

	@Override
	@Transactional
	public NoticeAudioView deleteAudio(ConsentNoticeRequest request) {
		if (request == null) {
			throw new ConsentNoticeException("projectId, context, languageCode and audioType are required");
		}
		int projectId = ConsentNoticeSupport.projectId(request.getProjectId());
		String context = ConsentNoticeSupport.context(request.getContext());
		ConsentLanguage language = support.language(request.getLanguageCode());
		ConsentNoticeAudioType type = NoticeAudioFiles.audioType(request.getAudioType());
		String user = ConsentNoticeSupport.user(request.getModifiedBy(), "modifiedBy");
		ConsentNotice draft = support.lockedDraft(projectId, context);
		ConsentNoticeTranslation row = support.row(draft.getNoticeVersionId(), language.getLanguageCode())
				.orElseThrow(() -> noMessage(language));
		String previous = type.ref(row);
		if (previous != null) {
			type.set(row, null, null);
			row.setModifiedBy(user);
			translationRepository.save(row);
			NoticeAudioFiles.afterCompletion(() -> files.deleteReplaced(draft, previous, null), () -> { });
		}
		return new NoticeAudioView(language.getLanguageCode(), type.name(), null, null);
	}

	static ConsentNoticeException noMessage(ConsentLanguage language) {
		return new ConsentNoticeException("Save the " + language.getLanguageName() + " message first");
	}
}
