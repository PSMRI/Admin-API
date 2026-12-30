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
package com.iemr.admin.repo.nikshay;

import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.nikshay.NikshayVillage;

@Repository
public interface NikshayVillageRepo extends CrudRepository<NikshayVillage, Integer> {

	@Query("select v from NikshayVillage v where v.nikshayFacilityID in (:facilityIDs) and v.deleted = false order by v.villageName")
	List<NikshayVillage> findByFacilityIDs(@Param("facilityIDs") List<Integer> facilityIDs);

	// Only the three columns the village dropdown uses, as [nikshayVillageID,
	// villageName, nikshayFacilityID]. A district can have 1 lakh+ village rows
	// (the same village repeated under each facility); loading full entities
	// for that was most of the response time.
	@Query("select v.nikshayVillageID, v.villageName, v.nikshayFacilityID from NikshayVillage v "
			+ "where v.nikshayFacilityID in (:facilityIDs) and v.deleted = false order by v.villageName, v.nikshayVillageID")
	List<Object[]> findLiteByFacilityIDs(@Param("facilityIDs") List<Integer> facilityIDs);
}
