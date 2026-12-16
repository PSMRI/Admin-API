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
 * One requested line of an indent. Either ItemID (Consumables / Medicines) or
 * AssetCategoryID (+ optional AssetModel) is filled, depending on the header's
 * IndentType.
 */
@Entity
@Table(name = "t_indent_item")
@Data
public class IndentItem {

	public static final String STATUS_PENDING = "Pending";
	public static final String STATUS_APPROVED = "Approved";
	public static final String STATUS_PARTIALLY_APPROVED = "Partially Approved";
	public static final String STATUS_REJECTED = "Rejected";
	public static final String STATUS_HOLD = "Hold";
	public static final String STATUS_FULFILLED = "Fulfilled";
	public static final String STATUS_CANCELLED = "Cancelled";

	public static final String LINE_ITEM = "ITEM";
	public static final String LINE_ASSET = "ASSET";

	public static final String ACTION_APPROVE = "Approve";
	public static final String ACTION_REJECT = "Reject";
	public static final String ACTION_HOLD = "Hold";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Expose
	@Column(name = "IndentItemID")
	private Integer indentItemId;

	@Expose
	@Column(name = "IndentID", nullable = false)
	private Integer indentId;

	@Expose
	@Column(name = "ItemID")
	private Integer itemId;

	@Expose
	@Column(name = "AssetCategoryID")
	private Integer assetCategoryId;

	@Expose
	@Column(name = "AssetModel")
	private String assetModel;

	@Expose
	@Column(name = "CurrentStock")
	private Integer currentStock;

	@Expose
	@Column(name = "ThresholdLevel")
	private Integer thresholdLevel;

	@Expose
	@Column(name = "BelowThreshold", nullable = false)
	private Boolean belowThreshold = Boolean.FALSE;

	@Expose
	@Column(name = "RequestedQty", nullable = false)
	private Integer requestedQty;

	@Expose
	@Column(name = "RequiredByDate")
	private Date requiredByDate;

	@Expose
	@Column(name = "Remarks")
	private String remarks;

	@Expose
	@Column(name = "ApprovedQty")
	private Integer approvedQty;

	@Expose
	@Column(name = "FulfilledQty", nullable = false)
	private Integer fulfilledQty = 0;

	@Expose
	@Column(name = "Action")
	private String action;

	@Expose
	@Column(name = "ActionReason")
	private String actionReason;

	@Expose
	@Column(name = "Status", nullable = false)
	private String status;

	@Expose
	@Column(name = "PossibleDuplicate", nullable = false)
	private Boolean possibleDuplicate = Boolean.FALSE;

	@Expose
	@Column(name = "DuplicateOfIndentID")
	private Integer duplicateOfIndentId;

	@Expose
	@Column(name = "ActionedBy")
	private String actionedBy;

	@Expose
	@Column(name = "ActionedDate")
	private Timestamp actionedDate;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted = Boolean.FALSE;

	@Column(name = "CreatedBy", nullable = false, updatable = false)
	private String createdBy;

	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private Timestamp createdDate;

	@Column(name = "ModifiedBy")
	private String modifiedBy;

	@Column(name = "LastModDate", insertable = false, updatable = false)
	private Timestamp lastModDate;

	/* ---------- enrichment for responses (not persisted) ---------- */

	/** ITEM or ASSET. */
	@Expose
	@Transient
	private String lineType;

	@Expose
	@Transient
	private String itemName;

	@Expose
	@Transient
	private String itemCategoryName;

	@Expose
	@Transient
	private String assetCode;

	/** Approver view only: supplying store's usable stock for this item / asset. */
	@Expose
	@Transient
	private Integer supplierAvailableStock;

	/** Approver view only. */
	@Expose
	@Transient
	private String duplicateOfIndentNumber;

	/** Approver view only: soonest-expiring, not-expired batch of the item in the approver's store with stock. */
	@Expose
	@Transient
	private String earliestExpiryBatchNo;

	/** Approver view only: that batch's expiry date, yyyy-MM-dd. */
	@Expose
	@Transient
	private String earliestExpiryDate;

	/** Approver view only. */
	@Expose
	@Transient
	private String duplicateOfIndentStatus;

	@Expose
	@Transient
	private String itemCode;

	@Expose
	@Transient
	private String itemClass;

	@Expose
	@Transient
	private String assetType;

	@Expose
	@Transient
	private String assetName;

	@Expose
	@Transient
	private Integer pendingQty;

	@Expose
	@Transient
	private String actionedByName;

	@Transient
	private OutputMapper outputMapper = new OutputMapper();

	@Override
	public String toString() {
		return OutputMapper.gson().toJson(this);
	}
}
