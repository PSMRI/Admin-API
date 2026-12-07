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

/** One SSD ANM / CHO compared with m_User, and what sync does with it. */
@Data
public class SsdAnmRow {

	/** A user has Employee ID = SSD emp_id. */
	public static final String IN_SYSTEM = "IN_SYSTEM";
	/** Username = emp_id but Employee ID blank (sync fills it) or different (update on request). */
	public static final String UPDATE_EMPLOYEE_ID = "UPDATE_EMPLOYEE_ID";
	/** Not in m_User: sync creates it (username = emp_id). */
	public static final String NEW = "NEW";
	/** No id match, but a user with the same name and designation exists: link or create on request. */
	public static final String NAME_MATCH = "NAME_MATCH";
	/** More than one user has this Employee ID. */
	public static final String DUPLICATE_EMPLOYEE_ID = "DUPLICATE_EMPLOYEE_ID";
	/** Not in m_User and the SSD list has no phone: cannot be created. */
	public static final String NO_PHONE = "NO_PHONE";
	/** Employee ID found on a user whose username is another phone: not synced. */
	public static final String NEED_PHONE_UPDATE = "NEED_PHONE_UPDATE";
	/** Phone is another user's contact number: not created. */
	public static final String CONTACT_IN_USE = "CONTACT_IN_USE";
	/** Same phone more than once in the SSD data. */
	public static final String DUPLICATE_PHONE = "DUPLICATE_PHONE";
	/** SSD designation is not ANM / CHO. */
	public static final String UNKNOWN_DESIGNATION = "UNKNOWN_DESIGNATION";
	/** emp_id or name missing in SSD. */
	public static final String INVALID = "INVALID";

	public static final String ACTION_CREATE = "CREATE";
	public static final String ACTION_UPDATE_EMPLOYEE_ID = "UPDATE_EMPLOYEE_ID";
	public static final String ACTION_LINK = "LINK";
	public static final String ACTION_NONE = "NONE";

	private String empId;
	/** 10-digit phone from SSD (username / contact number), null when SSD has none. */
	private String mobile;
	/** Phone exactly as in SSD (shown when it is not a valid mobile). */
	private String ssdPhone;
	private String name;
	/** SSD desg_name, e.g. "ANM (RBSK)". */
	private String ssdDesignation;
	/** AMRIT designation it maps to: ANM or CHO. */
	private String designation;
	private String districtName;
	private String bphcName;
	private String facilityName;
	private String statusWork;

	private boolean inSystem;
	private Integer existingUserId;
	private String existingUserName;
	private String existingEmployeeId;
	private String existingName;
	private String existingDesignation;

	private String matchStatus;
	/** CREATE, UPDATE_EMPLOYEE_ID, LINK or NONE. */
	private String action;
	/** Done by a normal sync (create, or fill a blank Employee ID). */
	private boolean syncable;
	/** Employee ID can be set on an existing user on request (replace / link). */
	private boolean employeeIdUpdatable;
	/** NAME_MATCH: can still be created as a new user on request. */
	private boolean creatableOnRequest;
	private String message;

	/** Filled by sync: CREATED, UPDATED, SKIPPED or FAILED. */
	private String syncResult;
	private Integer syncedUserId;
}
