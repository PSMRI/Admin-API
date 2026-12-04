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
package com.iemr.admin.service.stockmovement;

/** Logged-in user's Inventory store, resolved from the token and Work Location Mapping. */
public class StockContext {

	public static final String NATIONAL = "National";
	public static final String STATE = "State";
	public static final String DISTRICT = "District";
	public static final String BLOCK = "Block/TU";

	public Integer userId;
	public String userName;
	public String userFullName;
	public Integer usrMappingId;
	public Integer roleId;
	public String roleName;
	/** National, State, District or Block/TU (from the store's location). */
	public String level;
	public Integer storeId;
	public String storeName;
	public String storeCode;
	public Integer parentStoreId;
	public String parentStoreName;
	public Integer stateId;
	public Integer districtId;
	public Integer blockId;
	public Integer providerServiceMapId;
	/** National roles only: SuperAdmin, Inventory SuperAdmin, National Store Manager. */
	public boolean canViewPrice;
	/** Store manager who may approve / transfer (District, State, National Store Manager). */
	public boolean approver;
	/** Block / TU Store User or District / State Store Manager. */
	public boolean requester;
	/** Super Admin / Inventory Super Admin / National Admin (may have no store). */
	public boolean globalViewer;

	public boolean isLevel(String expected) {
		return expected.equals(level);
	}

	public boolean hasStore() {
		return storeId != null;
	}
}
