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

/** SSD auto-mapping request (preview / apply). */
@Data
public class SsdMapRequest {
	/** ASHA (SSD ASHA list) or ANM (SSD ANM / CHO list). */
	private String source;
	/** ASHA source: SSD dist_id. */
	private Integer distId;
	/** ANM source: SSD district_name. */
	private String districtName;
	/** Service line of the work location (m_ProviderServiceMapping), e.g. FLW / HWC of Assam. */
	private Integer providerServiceMapID;
	private Integer workingLocationID;
	private Integer ashaRoleID;
	private Integer anmRoleID;
	private Integer choRoleID;
	/** apply: only these SSD ids (MCTS id / emp_id). Empty = every row that can be mapped. */
	private List<String> ssdIds;
}
