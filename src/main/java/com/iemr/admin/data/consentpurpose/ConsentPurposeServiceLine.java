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
 * A service line a consent purpose applies to ({@code db_identity.cm_purpose_serviceline}, AMRIT-DB V44). One row per
 * purpose code and service line, for every version of the purpose; a removed service line is soft-deleted and
 * restored if mapped again. Central only: consent capture and van sync do not read it.
 */
@Entity
@Table(name = "cm_purpose_serviceline", catalog = "db_identity")
@Data
public class ConsentPurposeServiceLine {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "PurposeServiceLineID")
	private Long purposeServiceLineId;

	@Column(name = "PurposeCode", nullable = false, updatable = false)
	private String purposeCode;

	@Column(name = "ServiceID", nullable = false, updatable = false)
	private Integer serviceId;

	@Column(name = "ServiceLine", nullable = false)
	private String serviceLine;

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
