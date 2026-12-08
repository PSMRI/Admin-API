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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Data;

/** One ASHA record as returned by the SSD portal (api_updated_asha_list.php). */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class SsdAsha {
	@JsonProperty("sl_no")
	private Long slNo;
	@JsonProperty("district_name")
	private String districtName;
	@JsonProperty("bphc_name")
	private String bphcName;
	@JsonProperty("health_facility")
	private String healthFacility;
	@JsonProperty("health_subfacility")
	private String healthSubfacility;
	/** MCTS id: saved as m_User.EmployeeID. */
	@JsonProperty("asha_mcts_emp_id")
	private String ashaMctsEmpId;
	@JsonProperty("asha_name")
	private String ashaName;
	/** Mobile: saved as m_User.ContactNo (username = Employee ID). */
	@JsonProperty("contact_no")
	private String contactNo;
	/** Emergency number, when SSD sends one (else the phone is used). */
	@JsonProperty("emergency_contact_no")
	@com.fasterxml.jackson.annotation.JsonAlias({ "emergency_no", "emergency_contact", "emergency_mobile",
			"emergency_number", "alternate_no", "alternate_mobile" })
	private String emergencyContactNo;
	/** 1 = active in SSD. */
	@JsonProperty("asha_status")
	private Integer ashaStatus;
	@JsonProperty("village")
	private String village;
	@JsonProperty("address")
	private String address;
	@JsonProperty("hi_name")
	private String hiName;
	@JsonProperty("dob")
	private String dob;
	/** working, inactive, resign, death, or empty. */
	@JsonProperty("asha_current_status")
	private String ashaCurrentStatus;
	@JsonProperty("doj")
	private String doj;
	@JsonProperty("cast")
	private String cast;
}
