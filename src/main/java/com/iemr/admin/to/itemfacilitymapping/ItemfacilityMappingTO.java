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
package com.iemr.admin.to.itemfacilitymapping;

public class ItemfacilityMappingTO {
	private Integer itemID1[];

	/** One threshold for every item in itemID1 (optional, whole number >= 0). */
	private Integer thresholdLevel;

	/** One threshold per item, same order as itemID1 (optional; overrides thresholdLevel). */
	private Integer thresholdLevels[];

	public Integer getThresholdLevel() {
		return thresholdLevel;
	}

	public void setThresholdLevel(Integer thresholdLevel) {
		this.thresholdLevel = thresholdLevel;
	}

	public Integer[] getThresholdLevels() {
		return thresholdLevels;
	}

	public void setThresholdLevels(Integer[] thresholdLevels) {
		this.thresholdLevels = thresholdLevels;
	}

	public Integer[] getItemID1() {
		return itemID1;
	}

	public void setItemID1(Integer[] itemID1) {
		this.itemID1 = itemID1;
	}	
	
	

}
