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
package com.iemr.admin.to.employeemaster;

import java.util.List;

public class Previleges1097_3 {
	
	
	Priveleges1097_2[] ID;
	private Integer providerServiceMapID;
	private Integer workingLocationID;
	private Integer stateID;
	private Integer districtID;
	private Integer blockID;
	private String blockName;
	private String[] villageID;
	private String[] villageName;
	private Integer facilityID;
	// Comma-joined list of Nikshay TU/Facility IDs (e.g. "12,45,78"), matching
	// M_UserServiceRoleMapping2's NikshayTUID/NikshayFacilityID columns.
	private String nikshayTUID;
	private String nikshayFacilityID;
	// Stop TB team (van), AMM-2496
	private Integer vanID;
	// Clinical Specialist doctor: the camps (vans) the doctor reviews
	private List<Integer> vanIDs;

	public List<Integer> getVanIDs() {
		return vanIDs;
	}

	public void setVanIDs(List<Integer> vanIDs) {
		this.vanIDs = vanIDs;
	}

	public Integer getVanID() {
		return vanID;
	}

	public void setVanID(Integer vanID) {
		this.vanID = vanID;
	}

	public Integer getProviderServiceMapID() {
		return providerServiceMapID;
	}
	public void setProviderServiceMapID(Integer providerServiceMapID) {
		this.providerServiceMapID = providerServiceMapID;
	}
	public Integer getWorkingLocationID() {
		return workingLocationID;
	}
	public void setWorkingLocationID(Integer workingLocationID) {
		this.workingLocationID = workingLocationID;
	}
	public Priveleges1097_2[] getID() {
		return ID;
	}
	public void setID(Priveleges1097_2[] iD) {
		this.ID = iD;
	}
	public Integer getStateID() {
		return stateID;
	}
	public void setStateID(Integer stateID) {
		this.stateID = stateID;
	}
	public Integer getDistrictID() {
		return districtID;
	}
	public void setDistrictID(Integer districtID) {
		this.districtID = districtID;
	}
	public Integer getBlockID() {
		return blockID;
	}
	public void setBlockID(Integer blockID) {
		this.blockID = blockID;
	}
	public String getBlockName() {
		return blockName;
	}
	public void setBlockName(String blockName) {
		this.blockName = blockName;
	}
	public String[] getVillageID() {
		return villageID;
	}
	public void setVillageID(String[] villageID) {
		this.villageID = villageID;
	}
	public String[] getVillageName() {
		return villageName;
	}
	public void setVillageName(String[] villageName) {
		this.villageName = villageName;
	}
	public Integer getFacilityID() {
		return facilityID;
	}
	public void setFacilityID(Integer facilityID) {
		this.facilityID = facilityID;
	}
	public String getNikshayTUID() {
		return nikshayTUID;
	}
	public void setNikshayTUID(String nikshayTUID) {
		this.nikshayTUID = nikshayTUID;
	}
	public String getNikshayFacilityID() {
		return nikshayFacilityID;
	}
	public void setNikshayFacilityID(String nikshayFacilityID) {
		this.nikshayFacilityID = nikshayFacilityID;
	}
}
