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

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

/**
 * One version of a consent notice ({@code db_identity.cm_notice}, owned by Consent-API). Read only here: Consent-API
 * creates the draft (A7, English) and publishes it (A8); Admin-API only adds the other languages to the draft.
 */
@Entity
@Immutable
@Table(name = "cm_notice", catalog = "db_identity")
@Data
public class ConsentNotice {

	public static final String DRAFT = "DRAFT";

	public static final String PUBLISHED = "PUBLISHED";

	@Id
	@Column(name = "NoticeVersionID")
	private Long noticeVersionId;

	@Column(name = "NoticeCode")
	private String noticeCode;

	@Column(name = "VersionNo")
	private Integer versionNo;

	@Column(name = "Context")
	private String context;

	@Column(name = "Status")
	private String status;

	@Column(name = "ProjectID")
	private Integer projectId;

	@Column(name = "PublishedAt")
	private Timestamp publishedAt;

	@Column(name = "Deleted")
	private Boolean deleted;
}
