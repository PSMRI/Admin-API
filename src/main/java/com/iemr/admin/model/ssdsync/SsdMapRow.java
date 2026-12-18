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

import lombok.Data;

/** One SSD ASHA / ANM / CHO and its work location (and supervisor) mapping. */
@Data
public class SsdMapRow {

	public static final String MAPPED = "MAPPED";
	public static final String READY = "READY";
	/** Supervisor already mapped to the sub-centre; some ASHAs of it are not under her yet. */
	public static final String ADD_ASHAS = "ADD_ASHAS";
	public static final String NO_USER = "NO_USER";
	public static final String NO_ROLE = "NO_ROLE";
	public static final String NO_FACILITY = "NO_FACILITY";
	public static final String AMBIGUOUS_FACILITY = "AMBIGUOUS_FACILITY";
	public static final String NOT_SUB_CENTRE = "NOT_SUB_CENTRE";
	public static final String NO_VILLAGES = "NO_VILLAGES";
	public static final String MAPPED_ELSEWHERE = "MAPPED_ELSEWHERE";
	/** ASHA inactive in SSD (asha_status 0 / resign / death / inactive): not mapped. */
	public static final String INACTIVE = "INACTIVE";

	/** ASHA, ANM or CHO. */
	private String kind;
	/** MCTS id (ASHA) or emp_id (ANM / CHO). */
	private String ssdId;
	private String name;
	private String mobile;
	private String ssdBlock;
	/** SSD sub-centre (ASHA health_subfacility, ANM hi_cd_curr_name). */
	private String ssdFacility;
	private List<String> ssdVillages = new ArrayList<>();

	private Integer userID;
	private String userName;
	private String employeeID;
	/** User found by username = SSD phone, but its Employee ID is blank / not the SSD id. */
	private boolean employeeIdUpdatable;
	/** SSD status text when inactive. */
	private String ssdStatus;
	private Integer roleID;
	private String roleName;

	private Integer facilityID;
	private String facilityName;
	private Integer blockID;
	private String blockName;
	private List<Integer> villageIDs = new ArrayList<>();
	private List<String> villageNames = new ArrayList<>();
	private String villageNote;

	/** Supervisor: ASHAs mapped to the sub-centre, and those to put under her. */
	private int ashaTotal;
	private List<Integer> ashaToMap = new ArrayList<>();

	/** Existing mapping of the user with this role (when not this sub-centre). */
	private String currentMapping;

	private String status;
	private boolean mappable;
	private String message;

	/** apply: MAPPED, SKIPPED or FAILED. */
	private String result;
}
