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
package com.iemr.admin.data.consentnotice;

import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * What a project has per language for one context ({@code getMessages}): its draft and published versions and, for
 * every active language, which texts and recordings each version has.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class NoticeMessagesView {

	private Integer projectId;

	private String context;

	private VersionView draft;

	private VersionView published;

	private List<LanguageStatusView> languages;

	/** One notice version. */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class VersionView {

		private Long noticeVersionId;

		private Integer versionNo;
	}

	/** One language: its status in the draft and in the published version ({@code null} = no message). */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class LanguageStatusView {

		private String languageCode;

		private String languageName;

		private LangStatus draft;

		private LangStatus published;
	}

	/** Which texts and recordings a message has. */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class LangStatus {

		private Boolean hasMessage;

		private Boolean hasDeclaration;

		private Boolean hasGuardianMessage;

		private Boolean hasMessageAudio;

		private Boolean hasDeclarationAudio;

		private Boolean hasGuardianAudio;

		private Boolean machineTranslated;
	}
}
