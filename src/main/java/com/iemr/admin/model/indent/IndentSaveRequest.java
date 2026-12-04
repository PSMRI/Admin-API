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

import java.math.BigDecimal;
import java.util.List;

import lombok.Data;

/**
 * Create / update an indent. Indent No., Indent Date, From Store and To Store
 * are always derived by the server and are ignored if sent.
 */
@Data
public class IndentSaveRequest {

	/** Null to create. Set to update an existing Draft. */
	private Integer indentId;

	/** Needed only when the user has more than one Inventory store mapping. */
	private Integer usrMappingId;

	/** CONSUMABLES_MEDICINES or ASSETS. */
	private String indentType;

	/** true = submit to the level above now; false/null = keep as Draft. */
	private Boolean submit;

	private String remarks;

	private List<Line> items;

	@Data
	public static class Line {
		/** Mandatory when indentType = CONSUMABLES_MEDICINES. */
		private Integer itemId;
		/** Mandatory when indentType = ASSETS. */
		private Integer assetCategoryId;
		/** Mandatory when indentType = ASSETS (from Asset Entry models). */
		private String assetModel;
		/** Mandatory, whole number greater than zero. */
		private BigDecimal requestedQty;
		/** Optional, yyyy-MM-dd, must be in the future. */
		private String requiredByDate;
		private String remarks;
	}
}
