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
package com.iemr.admin.repo.ssdsync;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.employeemaster.AshaSupervisorMapping;
import com.iemr.admin.data.employeemaster.M_UserServiceRoleMapping2;
import com.iemr.admin.data.locationmaster.DistrictBlock;
import com.iemr.admin.data.store.FacilityVillageMapping;
import com.iemr.admin.data.store.M_Facility;

/** Batch look-ups for the SSD work location / supervisor auto-mapping. */
@Repository
public interface SsdMappingRepo extends CrudRepository<M_Facility, Integer> {

	@Query("SELECT f FROM M_Facility f WHERE f.districtID = :districtID AND f.deleted = false")
	List<M_Facility> findActiveFacilitiesByDistrict(@Param("districtID") Integer districtID);

	@Query("SELECT b FROM DistrictBlock b WHERE b.districtID = :districtID")
	List<DistrictBlock> findBlocksByDistrict(@Param("districtID") Integer districtID);

	@Query("SELECT v FROM FacilityVillageMapping v WHERE v.facilityID IN :facilityIDs AND v.deleted = false")
	List<FacilityVillageMapping> findVillagesByFacilities(@Param("facilityIDs") Collection<Integer> facilityIDs);

	@Query("SELECT u FROM M_UserServiceRoleMapping2 u WHERE u.userID IN :userIDs AND u.deleted = false"
			+ " AND u.providerServiceMapID = :psm")
	List<M_UserServiceRoleMapping2> findActiveRoleMappings(@Param("userIDs") Collection<Integer> userIDs,
			@Param("psm") Integer psm);

	@Query("SELECT u FROM M_UserServiceRoleMapping2 u WHERE u.facilityID IN :facilityIDs AND u.roleID = :roleID"
			+ " AND u.deleted = false AND u.providerServiceMapID = :psm")
	List<M_UserServiceRoleMapping2> findActiveRoleMappingsByFacilities(
			@Param("facilityIDs") Collection<Integer> facilityIDs, @Param("roleID") Integer roleID,
			@Param("psm") Integer psm);

	@Query("SELECT a FROM AshaSupervisorMapping a WHERE a.facilityID IN :facilityIDs AND a.deleted = false")
	List<AshaSupervisorMapping> findActiveSupervisorMappings(@Param("facilityIDs") Collection<Integer> facilityIDs);
}
