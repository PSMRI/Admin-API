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
package com.iemr.admin.repo.clinicalspecialist;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.iemr.admin.data.employeemaster.M_User1;

/**
 * Duplicate checks for Clinical Specialist doctors: m_user rows with IsClinicianSpecialist = 1.
 */
@org.springframework.stereotype.Repository
public interface ClinicalSpecialistRepo extends Repository<M_User1, Integer> {

	/** Doctors (active, deactivated or locked), other than excludeUserID (null for none), with this phone. */
	@Query(value = "SELECT COUNT(*) FROM m_user u WHERE u.IsClinicianSpecialist = true AND u.ContactNo = :contactNo"
			+ " AND (:excludeUserID IS NULL OR u.UserID <> :excludeUserID)", nativeQuery = true)
	long countDoctorsWithPhone(@Param("contactNo") String contactNo, @Param("excludeUserID") Integer excludeUserID);

	/** Doctors (any status), other than excludeUserID (null for none), with this email (case-insensitive). */
	@Query(value = "SELECT COUNT(*) FROM m_user u WHERE u.IsClinicianSpecialist = true"
			+ " AND LOWER(u.EmailID) = LOWER(:emailID)"
			+ " AND (:excludeUserID IS NULL OR u.UserID <> :excludeUserID)", nativeQuery = true)
	long countDoctorsWithEmail(@Param("emailID") String emailID, @Param("excludeUserID") Integer excludeUserID);
}
