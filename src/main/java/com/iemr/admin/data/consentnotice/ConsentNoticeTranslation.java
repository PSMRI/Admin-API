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

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Data;
import lombok.ToString;

/**
 * A consent message in one language for one notice version ({@code db_identity.cm_notice_translation}, owned by
 * Consent-API): message sections, patient declaration, guardian message, helpline script and the three recordings
 * (AMRIT-DB V46). The text is never logged ({@code toString} leaves it out). The van/sync columns are not mapped,
 * except {@code Processed}, which is reset to {@code N} on every update so the change is synced again.
 */
@Entity
@Table(name = "cm_notice_translation", catalog = "db_identity")
@Data
public class ConsentNoticeTranslation {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "TranslationID")
	private Long translationId;

	@Column(name = "NoticeVersionID", nullable = false, updatable = false)
	private Long noticeVersionId;

	@Column(name = "LanguageCode", nullable = false, updatable = false)
	private String languageCode;

	@Column(name = "LanguageName")
	private String languageName;

	@ToString.Exclude
	@Column(name = "Body", nullable = false)
	private String body;

	@ToString.Exclude
	@Column(name = "DataItems")
	private String dataItems;

	@ToString.Exclude
	@Column(name = "Retention")
	private String retention;

	@ToString.Exclude
	@Column(name = "Recipients")
	private String recipients;

	@ToString.Exclude
	@Column(name = "WithdrawalInfo")
	private String withdrawalInfo;

	@ToString.Exclude
	@Column(name = "GrievanceInfo")
	private String grievanceInfo;

	@Column(name = "TextHash")
	private String textHash;

	@Column(name = "TextHashVersion")
	private Integer textHashVersion;

	@Column(name = "AudioRef")
	private String audioRef;

	@Column(name = "DeclarationAudioRef")
	private String declarationAudioRef;

	@Column(name = "RepresentativeDeclarationAudioRef")
	private String representativeDeclarationAudioRef;

	@Column(name = "AudioSHA256")
	private String audioSha256;

	@Column(name = "DeclarationAudioSHA256")
	private String declarationAudioSha256;

	@Column(name = "RepresentativeDeclarationAudioSHA256")
	private String representativeDeclarationAudioSha256;

	@ToString.Exclude
	@Column(name = "HelplineScript")
	private String helplineScript;

	@ToString.Exclude
	@Column(name = "Declaration")
	private String declaration;

	@ToString.Exclude
	@Column(name = "RepresentativeDeclaration")
	private String representativeDeclaration;

	@Column(name = "MachineTranslated", nullable = false)
	private Boolean machineTranslated = false;

	@Column(name = "SourceVersion")
	private Integer sourceVersion;

	@Column(name = "CreatedBy", nullable = false, updatable = false)
	private String createdBy;

	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private Timestamp createdDate;

	@Column(name = "ModifiedBy")
	private String modifiedBy;

	@Column(name = "LastModDate", insertable = false, updatable = false)
	private Timestamp lastModDate;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted = false;

	@Column(name = "Processed", insertable = false)
	private String processed;

	@PreUpdate
	void markForSync() {
		processed = "N";
	}
}
