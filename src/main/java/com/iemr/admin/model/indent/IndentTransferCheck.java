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

import java.util.ArrayList;
import java.util.List;

import lombok.Data;

/** The parts of a TRANSFER movement that are checked against its indent. */
@Data
public class IndentTransferCheck {
	private Integer againstIndentId;
	private Integer usrMappingId;
	/** Sending store (must be the indent's To Store). Derived from the user when null. */
	private Integer fromFacilityId;
	/** Receiving store (must be the indent's From Store). */
	private Integer toFacilityId;
	private List<Line> lines = new ArrayList<>();

	@Data
	public static class Line {
		/** 0-based position in the request (set by the parser). */
		private Integer lineIndex;
		/** Indent line this transfer line fulfils (recommended). */
		private Integer indentItemId;
		private Integer itemId;
		private Integer assetId;
		private Integer transferredQuantity;
	}
}
