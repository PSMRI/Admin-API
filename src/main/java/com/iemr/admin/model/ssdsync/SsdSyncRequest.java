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

/**
 * Sync request. With allPages = true every page of the district is synced;
 * otherwise only the given page, and only the MCTS ids in mctsIds when it is not empty.
 */
@Data
public class SsdSyncRequest {
	/** SSD district id (dist_id). */
	private Integer distId;
	private Integer page;
	private Integer limit;
	/** ASHAs to sync on that page (single / selected sync). Empty = the whole page. */
	private List<String> mctsIds;
	/** Sync every page of the district. */
	private Boolean allPages;
	/** m_User.ServiceProviderID for new users (same as Bulk Upload). */
	private Integer serviceProviderID;
	/**
	 * Replace the Employee ID of EMPLOYEE_ID_MISMATCH users with the SSD MCTS id.
	 * Needs mctsIds; only those rows are touched and nothing is created.
	 */
	private Boolean replaceEmployeeId;
}
