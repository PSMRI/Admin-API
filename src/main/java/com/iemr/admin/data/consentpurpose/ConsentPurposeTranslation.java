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
package com.iemr.admin.data.consentpurpose;

import java.sql.Timestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Data;

/**
 * A purpose name and description in one language, for one purpose version ({@code db_identity.cm_purpose_translation},
 * AMRIT-DB V46). English stays in {@code cm_purpose}. The van/sync columns are not mapped, except {@code Processed},
 * which is reset to {@code N} on every update so the change is synced again.
 */
@Entity
@Table(name = "cm_purpose_translation", catalog = "db_identity")
@Data
public class ConsentPurposeTranslation {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "PurposeTranslationID")
	private Long purposeTranslationId;

	@Column(name = "PurposeID", nullable = false, updatable = false)
	private Long purposeId;

	@Column(name = "PurposeCode", nullable = false, updatable = false)
	private String purposeCode;

	@Column(name = "LanguageCode", nullable = false, updatable = false)
	private String languageCode;

	@Column(name = "Name", nullable = false)
	private String name;

	@Column(name = "Description")
	private String description;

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
