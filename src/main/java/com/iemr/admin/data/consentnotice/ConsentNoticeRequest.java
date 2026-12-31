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
package com.iemr.admin.data.consentnotice;

import lombok.Data;
import lombok.ToString;

/**
 * Body of the {@code /consentNotice} JSON endpoints: {@code getMessages} ({@code projectId}, {@code context}),
 * {@code getMessage} (+ {@code languageCode}, {@code version}), {@code saveMessage} (+ the text fields and
 * {@code createdBy}) and {@code deleteAudio} (+ {@code audioType}, {@code modifiedBy}). The text is never logged.
 */
@Data
public class ConsentNoticeRequest {

	private Integer projectId;

	private String context;

	private String languageCode;

	/** {@code DRAFT} or {@code PUBLISHED} ({@code getMessage}). */
	private String version;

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

	/** {@code MESSAGE}, {@code DECLARATION} or {@code GUARDIAN} ({@code deleteAudio}). */
	private String audioType;

	@ToString.Exclude
	private String createdBy;

	@ToString.Exclude
	private String modifiedBy;
}
