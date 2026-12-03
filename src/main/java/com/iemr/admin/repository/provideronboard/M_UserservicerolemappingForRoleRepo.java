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
package com.iemr.admin.repository.provideronboard;

import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.provideronboard.M_UserservicerolemappingForRole;

@Repository
public interface M_UserservicerolemappingForRoleRepo extends CrudRepository<M_UserservicerolemappingForRole, Integer>{
	
	@Query("SELECT u FROM M_UserservicerolemappingForRole u WHERE u.uSRMappingID=:uSRMappingID")
	M_UserservicerolemappingForRole findByUSRMappingID(Integer uSRMappingID);

	/* Active provider admin (role 11) location mappings of a user; serviceID optional (null = all servicelines) */
	@Query(value = "SELECT usr.USRMappingID, usr.ProviderServiceMapID, psm.ServiceID, sm.ServiceName, "
			+ " psm.StateID, st.StateName, usr.DistrictID, d.DistrictName, usr.Blockid, usr.BlockName "
			+ " FROM m_userservicerolemapping usr "
			+ " JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
			+ " LEFT JOIN m_servicemaster sm ON sm.ServiceID = psm.ServiceID "
			+ " LEFT JOIN m_state st ON st.StateID = psm.StateID "
			+ " LEFT JOIN m_district d ON d.DistrictID = usr.DistrictID "
			+ " WHERE usr.UserID = :userID AND usr.RoleID = 11 AND usr.Deleted = false AND psm.Deleted = false "
			+ " AND (:serviceID IS NULL OR psm.ServiceID = :serviceID) "
			+ " ORDER BY sm.ServiceName, st.StateName, d.DistrictName, usr.BlockName", nativeQuery = true)
	List<Object[]> getAdminLocationScope(@Param("userID") Integer userID, @Param("serviceID") Integer serviceID);

}
