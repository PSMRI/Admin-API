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
package com.iemr.admin.data.indent;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.annotations.Expose;
import com.iemr.admin.utils.mapper.OutputMapper;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.Data;

/**
 * Indent header. One indent is raised by a store (FromFacilityID) to the store
 * directly above it (ToFacilityID) and carries one or more {@link IndentItem}
 * lines.
 */
@Entity
@Table(name = "t_indent_request")
@Data
public class Indent {

	public static final String TYPE_CONSUMABLES_MEDICINES = "CONSUMABLES_MEDICINES";
	public static final String TYPE_ASSETS = "ASSETS";

	public static final String STATUS_DRAFT = "Draft";
	public static final String STATUS_SUBMITTED = "Submitted";
	public static final String STATUS_APPROVED = "Approved";
	public static final String STATUS_PARTIALLY_APPROVED = "Partially Approved";
	public static final String STATUS_REJECTED = "Rejected";
	public static final String STATUS_FULFILLED = "Fulfilled";
	public static final String STATUS_HOLD = "Hold";
	public static final String STATUS_CANCELLED = "Cancelled";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Expose
	@Column(name = "IndentID")
	private Integer indentId;

	@Expose
	@Column(name = "IndentNumber", nullable = false, updatable = false)
	private String indentNumber;

	@Expose
	@Column(name = "IndentDate", nullable = false)
	private Date indentDate;

	@Expose
	@Column(name = "IndentType", nullable = false)
	private String indentType;

	@Expose
	@Column(name = "FromFacilityID", nullable = false)
	private Integer fromFacilityId;

	@Expose
	@Column(name = "ToFacilityID", nullable = false)
	private Integer toFacilityId;

	/** Admin above who gets the indent (sent by the admin screens). */
	@Expose
	@Column(name = "ToUserID")
	private Integer toUserId;

	/** Store manager (logged-in user) of the requesting store who raised / submitted the indent. */
	@Expose
	@Column(name = "StoreManagerID")
	private Integer storeManagerId;

	@Expose
	@Column(name = "StoreManagerName")
	private String storeManagerName;

	@Expose
	@Column(name = "ProviderServiceMapID")
	private Integer providerServiceMapId;

	@Expose
	@Column(name = "Status", nullable = false)
	private String status;

	@Expose
	@Column(name = "PossibleDuplicate", nullable = false)
	private Boolean possibleDuplicate = Boolean.FALSE;

	@Expose
	@Column(name = "Remarks")
	private String remarks;

	@Expose
	@Column(name = "SubmittedBy")
	private String submittedBy;

	@Expose
	@Column(name = "SubmittedDate")
	private Timestamp submittedDate;

	@Expose
	@Column(name = "ActionedBy")
	private String actionedBy;

	@Expose
	@Column(name = "ActionedDate")
	private Timestamp actionedDate;

	@Expose
	@Column(name = "FulfilledDate")
	private Timestamp fulfilledDate;

	@Expose
	@Column(name = "CancelReason")
	private String cancelReason;

	@Expose
	@Column(name = "CancelledBy")
	private String cancelledBy;

	@Expose
	@Column(name = "CancelledDate")
	private Timestamp cancelledDate;

	@Column(name = "PendingAlertRaised", nullable = false)
	private Boolean pendingAlertRaised = Boolean.FALSE;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted = Boolean.FALSE;

	@Expose
	@Column(name = "CreatedBy", nullable = false, updatable = false)
	private String createdBy;

	@Expose
	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private Timestamp createdDate;

	@Expose
	@Column(name = "ModifiedBy")
	private String modifiedBy;

	@Column(name = "LastModDate", insertable = false, updatable = false)
	private Timestamp lastModDate;

	/* ---------- enrichment for responses (not persisted) ---------- */

	@Expose
	@Transient
	private String fromStoreName;

	@Expose
	@Transient
	private String toStoreName;

	@Expose
	@Transient
	private String submittedByName;

	@Expose
	@Transient
	private String actionedByName;

	/** Days waiting on the approver (Submitted / Hold only). */
	@Expose
	@Transient
	private Long pendingDays;

	/** Days from submission to the approver's last action (or to now while pending). */
	@Expose
	@Transient
	private Long ageingDays;

	@Expose
	@Transient
	private Boolean pendingAlert;

	@Expose
	@Transient
	private List<IndentItem> items = new ArrayList<>();

	@Transient
	private OutputMapper outputMapper = new OutputMapper();

	@Override
	public String toString() {
		return OutputMapper.gson().toJson(this);
	}
}
