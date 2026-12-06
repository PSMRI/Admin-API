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

import com.iemr.admin.data.employeemaster.M_User1;

/** Batch look-ups of existing m_User rows for the SSD ASHA sync (one query per page, not per ASHA). */
@Repository
public interface SsdUserLookupRepo extends CrudRepository<M_User1, Integer> {

	@Query("SELECT u FROM M_User1 u WHERE u.deleted = false AND u.userName IN :userNames")
	List<M_User1> findActiveByUserNames(@Param("userNames") Collection<String> userNames);

	@Query("SELECT u FROM M_User1 u WHERE u.deleted = false AND TRIM(u.employeeID) IN :employeeIds")
	List<M_User1> findActiveByEmployeeIds(@Param("employeeIds") Collection<String> employeeIds);

	@Query("SELECT u FROM M_User1 u WHERE u.deleted = false AND u.contactNo IN :contactNos")
	List<M_User1> findActiveByContactNos(@Param("contactNos") Collection<String> contactNos);

	@Query("SELECT COUNT(s) FROM M_ServiceProvider s WHERE s.serviceProviderID = :id")
	long countServiceProviders(@Param("id") Integer id);

	/** Users of the given designations whose "first last" name (lower case) is in nameKeys. */
	@Query("SELECT u FROM M_User1 u WHERE u.deleted = false AND u.designationID IN :designationIds"
			+ " AND LOWER(CONCAT(COALESCE(u.firstName, ''), ' ', COALESCE(u.lastName, ''))) IN :nameKeys")
	List<M_User1> findActiveByDesignationAndNameKeys(@Param("designationIds") Collection<Integer> designationIds,
			@Param("nameKeys") Collection<String> nameKeys);
}
