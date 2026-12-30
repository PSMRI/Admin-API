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
import java.util.List;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A purpose as Admin-UI shows it: its latest version, with the service lines it applies to. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ConsentPurposeView {

	private String purposeCode;

	private Integer version;

	private String name;

	private String description;

	private String legalBasis;

	private Boolean isMandatory;

	private Boolean isWithdrawable;

	private Integer validityDays;

	private Boolean isActive;

	private List<ServiceLineView> serviceLines;

	private String createdBy;

	private Timestamp createdDate;

	private String modifiedBy;

	private Timestamp lastModDate;

	/** One mapped service line. */
	@Data
	@NoArgsConstructor
	@AllArgsConstructor
	public static class ServiceLineView {

		private Integer serviceID;

		private String serviceName;
	}
}
