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

import lombok.Data;

/** One SSD ASHA compared with m_User: what we have, and what sync would do. */
@Data
public class SsdAshaRow {

	/** Already in m_User with the same mobile (username) and Employee ID. */
	public static final String IN_SYSTEM = "IN_SYSTEM";
	/** Mobile found as username but the user has no Employee ID: sync fills it. */
	public static final String UPDATE_EMPLOYEE_ID = "UPDATE_EMPLOYEE_ID";
	/** Not in m_User at all: sync creates the user. */
	public static final String NEW = "NEW";
	/** Employee ID matches a user whose username is a different mobile: not synced. */
	public static final String NEED_PHONE_UPDATE = "NEED_PHONE_UPDATE";
	/** Mobile found as username but that user has a different Employee ID: not synced. */
	public static final String EMPLOYEE_ID_MISMATCH = "EMPLOYEE_ID_MISMATCH";
	/** Mobile is free as username but used as another user's contact number: not synced. */
	public static final String CONTACT_IN_USE = "CONTACT_IN_USE";
	/** Not in m_User and inactive in SSD (asha_status 0 / resign / death / inactive): not created. */
	public static final String INACTIVE = "INACTIVE";
	/** Mobile or MCTS id missing / invalid in SSD: not synced. */
	public static final String INVALID = "INVALID";
	/** Same mobile or MCTS id appears more than once in the SSD data: not synced. */
	public static final String DUPLICATE_IN_SSD = "DUPLICATE_IN_SSD";

	public static final String ACTION_CREATE = "CREATE";
	public static final String ACTION_UPDATE_EMPLOYEE_ID = "UPDATE_EMPLOYEE_ID";
	/** Replace a mismatched Employee ID with the SSD MCTS id (only on explicit request). */
	public static final String ACTION_REPLACE_EMPLOYEE_ID = "REPLACE_EMPLOYEE_ID";
	public static final String ACTION_NONE = "NONE";

	private Long slNo;
	private String mctsId;
	private String ashaName;
	private String mobile;
	private String districtName;
	private String bphcName;
	private String healthFacility;
	private String healthSubfacility;
	private String village;
	private Integer ssdAshaStatus;
	private String ssdCurrentStatus;
	private String dob;
	private String doj;

	/** true when the ASHA is already in m_User (by mobile username or by Employee ID). */
	private boolean inSystem;
	private Integer existingUserId;
	private String existingUserName;
	private String existingEmployeeId;
	private String existingName;

	private String matchStatus;
	/** CREATE, UPDATE_EMPLOYEE_ID, REPLACE_EMPLOYEE_ID or NONE. */
	private String action;
	private boolean syncable;
	/**
	 * Already registered user (username = mobile) whose Employee ID is blank
	 * (UPDATE_EMPLOYEE_ID) or different (EMPLOYEE_ID_MISMATCH) and can be set to
	 * the SSD MCTS id (no other user has that MCTS id). A different Employee ID is
	 * never replaced by a normal sync, only when the request has
	 * replaceEmployeeId = true and lists the MCTS id.
	 */
	private boolean employeeIdUpdatable;
	private String message;

	/** Filled by sync: CREATED, UPDATED, SKIPPED or FAILED. */
	private String syncResult;
	private Integer syncedUserId;
}
