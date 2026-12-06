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
package com.iemr.admin.model.ssdsync;

import java.util.List;

import lombok.Data;

/** Sync request for SSD ANM / CHO. */
@Data
public class SsdAnmSyncRequest {
	/** SSD district_name, e.g. "Darrang". */
	private String districtName;
	/** ALL (default), ANM or CHO. */
	private String designation;
	private Integer page;
	private Integer limit;
	/** emp_ids to sync on that page (single / selected). Empty = whole page. */
	private List<String> empIds;
	/** Whole district (all pages). */
	private Boolean allPages;
	/** Set Employee ID on existing users: different Employee ID, or same-name user (link). Needs empIds. */
	private Boolean replaceEmployeeId;
	/** Create same-name (NAME_MATCH) rows as new users. Needs empIds. */
	private Boolean forceCreate;
	/** m_User.ServiceProviderID for new users. */
	private Integer serviceProviderID;
}
