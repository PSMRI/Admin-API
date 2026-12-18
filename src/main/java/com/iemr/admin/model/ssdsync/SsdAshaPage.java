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

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;

/** One page of the SSD portal response. */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SsdAshaPage {
	private String status;
	private String message;
	@JsonProperty("dist_id")
	private Integer distId;
	@JsonProperty("district_name")
	private String districtName;
	@JsonProperty("district_total_count")
	private Integer districtTotalCount;
	private Integer page;
	private Integer limit;
	private Integer count;
	@JsonProperty("total_pages")
	private Integer totalPages;
	private List<SsdAsha> data = new ArrayList<>();
}
