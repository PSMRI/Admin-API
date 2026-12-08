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

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;

/** One ANM / CHO from the SSD portal api_updated_anm_cho_list.php. */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SsdAnm {
	@JsonProperty("emp_id")
	private String empId;
	@JsonProperty("emp_name")
	private String empName;
	@JsonProperty("desg_name")
	private String desgName;
	@JsonProperty("district_name")
	private String districtName;
	@JsonProperty("bphc_name")
	private String bphcName;
	@JsonProperty("hi_cd_curr_name")
	private String facilityName;
	@JsonProperty("status_work")
	private String statusWork;
	/** Phone: SSD sends mobile_number (other names accepted too). */
	@JsonProperty("mobile_number")
	@JsonAlias({ "contact_no", "mobile", "mobile_no", "phone", "phone_no", "contact_number", "contact" })
	private String contactNo;
	/** Emergency number, when SSD sends one (else the phone is used). */
	@JsonProperty("emergency_contact_no")
	@com.fasterxml.jackson.annotation.JsonAlias({ "emergency_no", "emergency_contact", "emergency_mobile",
			"emergency_number", "alternate_no", "alternate_mobile" })
	private String emergencyContactNo;
}
