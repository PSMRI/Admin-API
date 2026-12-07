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
package com.iemr.admin.model.indent;

import lombok.Data;

/**
 * Query parameters shared by the paginated indent lists (raised, forApproval,
 * register, register/export). All optional unless the API says otherwise.
 */
@Data
public class IndentListFilter {
	private Integer usrMappingId;
	/** Comma separated statuses. */
	private String status;
	/** CONSUMABLES_MEDICINES or ASSETS. */
	private String indentType;
	/** Indent date from, yyyy-MM-dd (inclusive). */
	private String fromDate;
	/** Indent date to, yyyy-MM-dd (inclusive). */
	private String toDate;
	/** Part of the indent number. */
	private String search;
	/** raised: one of the caller's own stores (mapping store or admin hierarchy store). */
	private Integer fromFacilityId;
	/** raised: service of the admin's mapping (narrows the admin hierarchy). Optional. */
	private Integer serviceID;
	private Integer toFacilityId;
	/** Register: location of the requesting store. */
	private Integer stateId;
	private Integer districtId;
	private Integer blockId;
	/** Register: only Submitted / Hold indents pending at least this many days. */
	private Integer minPendingDays;
	/** forApproval: only indents flagged as possible duplicates. */
	private Boolean onlyDuplicates;
	/** forApproval: only indents pending beyond the alert days. */
	private Boolean onlyAlerts;
	/** 1-based, default 1. */
	private Integer pageNo;
	/** Default 20, max 100. */
	private Integer pageSize;
	/** Register: indentDate (default), pendingDays, status. */
	private String sortBy;
	/** asc or desc (default). */
	private String sortDir;
}
