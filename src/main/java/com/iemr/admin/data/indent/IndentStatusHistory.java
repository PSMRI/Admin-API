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

/** Append-only status trail for an indent and its lines. */
@Entity
@Table(name = "t_indent_status_history")
@Data
public class IndentStatusHistory {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Expose
	@Column(name = "HistoryID")
	private Integer historyId;

	@Expose
	@Column(name = "IndentID", nullable = false)
	private Integer indentId;

	@Expose
	@Column(name = "IndentItemID")
	private Integer indentItemId;

	@Expose
	@Column(name = "FromStatus")
	private String fromStatus;

	@Expose
	@Column(name = "ToStatus", nullable = false)
	private String toStatus;

	@Expose
	@Column(name = "Reason")
	private String reason;

	@Expose
	@Column(name = "CreatedBy", nullable = false)
	private String createdBy;

	/** Store the actor acted for (requesting or supplying store); null for system changes. */
	@Column(name = "ActorFacilityID")
	private Integer actorFacilityId;

	@Expose
	@Column(name = "CreatedDate", updatable = false)
	private Timestamp createdDate;

	@Expose
	@Transient
	private String createdByName;

	@Expose
	@Transient
	private String createdByStore;

	@Expose
	@Transient
	private String indentItemName;

	@Transient
	private OutputMapper outputMapper = new OutputMapper();

	@Override
	public String toString() {
		return OutputMapper.gson().toJson(this);
	}
}
