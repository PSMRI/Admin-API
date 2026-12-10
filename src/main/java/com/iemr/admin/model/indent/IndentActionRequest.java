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

import java.util.List;

import lombok.Data;

/** Approver decision (Approve / Reject / Hold) on one or more indent lines. */
@Data
public class IndentActionRequest {

	private Integer indentId;

	/** Needed only when the approver has more than one Inventory store mapping. */
	private Integer usrMappingId;

	/** Optional: service line of an admin approver (narrows their adminHierarchy stores). */
	private Integer serviceID;

	private List<Line> items;

	@Data
	public static class Line {
		private Integer indentItemId;
		/** Approve, Reject or Hold. */
		private String action;
		/** 0..RequestedQty. Required for Approve. Ignored for Reject / Hold. */
		private Integer approvedQty;
		/** Mandatory for Reject, Hold, or Approve with approvedQty = 0. */
		private String reason;
	}
}
