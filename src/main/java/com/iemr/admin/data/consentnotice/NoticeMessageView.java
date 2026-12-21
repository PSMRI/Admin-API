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

import java.sql.Timestamp;

import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/**
 * One consent message in one language ({@code getMessage}, {@code saveMessage}): the text fields and the three
 * recordings. When the version has no message in the language, only the identifying fields are set.
 */
@Data
@NoArgsConstructor
public class NoticeMessageView {

	private Integer projectId;

	private String context;

	/** {@code DRAFT} or {@code PUBLISHED}. */
	private String version;

	private Long noticeVersionId;

	private Integer versionNo;

	private String languageCode;

	private String languageName;

	@ToString.Exclude
	private String body;

	@ToString.Exclude
	private String dataItems;

	@ToString.Exclude
	private String retention;

	@ToString.Exclude
	private String recipients;

	@ToString.Exclude
	private String withdrawalInfo;

	@ToString.Exclude
	private String grievanceInfo;

	@ToString.Exclude
	private String declaration;

	@ToString.Exclude
	private String representativeDeclaration;

	@ToString.Exclude
	private String helplineScript;

	private String audioRef;

	private String declarationAudioRef;

	private String representativeDeclarationAudioRef;

	private String audioSha256;

	private String declarationAudioSha256;

	private String representativeDeclarationAudioSha256;

	private String textHash;

	private Boolean machineTranslated;

	private String modifiedBy;

	private Timestamp lastModDate;
}
