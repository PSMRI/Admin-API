/*
* AMRIT – Accessible Medical Records via Integrated Technologies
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
package com.iemr.admin.data.nikshay;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.Data;

/**
 * Links a BenRegId to its details and address rows (db_identity.i_beneficiarymapping).
 * Mapped read-only, with only the columns the Ni-kshay upload needs. db_identity
 * is a separate database on the same MySQL server, so it's given as the catalog.
 */
@Data
@Entity
@Table(name = "i_beneficiarymapping", catalog = "db_identity")
public class NikshayBenMapping {

	@Id
	@Column(name = "BenMapId")
	private Long benMapId;

	@Column(name = "BenRegId")
	private Long benRegId;

	// BenDetailsId and BenAddressId: the row's VanSerialNo (with VanID) for rows synced from the
	// app, the primary key for rows created on the server (by the mapping's CreatedBy)
	@Column(name = "BenDetailsId")
	private Long benDetailsId;

	@Column(name = "BenAddressId")
	private Long benAddressId;

	@Column(name = "VanID")
	private Integer vanID;

	@Column(name = "CreatedBy")
	private String createdBy;

	@Column(name = "Deleted")
	private Boolean deleted;
}
