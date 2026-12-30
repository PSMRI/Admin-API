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
 * One version of a consent purpose ({@code db_identity.cm_purpose}, owned by Consent-API). A change to a purpose adds
 * a version; only the newest version of a code is active, because Consent-API reads the latest active version. The
 * van/sync columns are not mapped, except {@code Processed}, which is reset to {@code N} on every update so the
 * change is synced again.
 */
@Entity
@Table(name = "cm_purpose", catalog = "db_identity")
@Data
public class ConsentPurpose {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "PurposeID")
	private Long purposeId;

	@Column(name = "PurposeCode", nullable = false, updatable = false)
	private String purposeCode;

	@Column(name = "Version", nullable = false, updatable = false)
	private Integer version;

	@Column(name = "Name", nullable = false)
	private String name;

	@Column(name = "Description")
	private String description;

	@Column(name = "LegalBasis")
	private String legalBasis;

	@Column(name = "IsMandatory", nullable = false)
	private Boolean mandatory;

	@Column(name = "IsWithdrawable", nullable = false)
	private Boolean withdrawable;

	@Column(name = "ValidityDays")
	private Integer validityDays;

	@Column(name = "IsActive", nullable = false)
	private Boolean active;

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
