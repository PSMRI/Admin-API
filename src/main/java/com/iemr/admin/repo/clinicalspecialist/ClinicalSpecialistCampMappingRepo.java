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

import java.util.List;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.clinicalspecialist.ClinicalSpecialistCampMapping;

@Repository
public interface ClinicalSpecialistCampMappingRepo extends CrudRepository<ClinicalSpecialistCampMapping, Long> {

	/** The doctor's row for this camp, linked or unlinked, or null. */
	ClinicalSpecialistCampMapping findByUserIDAndVanID(Integer userID, Integer vanID);

	/** The doctor's camp rows that are currently linked. */
	List<ClinicalSpecialistCampMapping> findByUserIDAndDeletedFalse(Integer userID);

	/** 1 when the role is the "Clinical Specialist" role (of any service line), else 0. */
	@Query(value = "SELECT COUNT(*) FROM m_role WHERE RoleID = :roleID AND RoleName = 'Clinical Specialist'",
			nativeQuery = true)
	long countClinicalSpecialistRole(@Param("roleID") Integer roleID);

	/**
	 * 1 when the user's designation is "Doctor" (by name, any case, not deleted; the name is used because
	 * DesignationIDs differ between environments), else 0.
	 */
	@Query(value = "SELECT COUNT(*) FROM m_user u JOIN m_designation d ON d.DesignationID = u.DesignationID"
			+ " WHERE u.UserID = :userID AND LOWER(TRIM(d.DesignationName)) = 'doctor'"
			+ " AND (d.Deleted IS NULL OR d.Deleted = false)", nativeQuery = true)
	long countDoctor(@Param("userID") Integer userID);

	/** Marks the user as a Clinical Specialist doctor (m_user.IsClinicianSpecialist = 1). */
	@Modifying
	@Query(value = "UPDATE m_user SET IsClinicianSpecialist = true WHERE UserID = :userID"
			+ " AND (IsClinicianSpecialist IS NULL OR IsClinicianSpecialist = false)", nativeQuery = true)
	int markClinicianSpecialist(@Param("userID") Integer userID);

	/** {VanID, VanName} of the camps a doctor is linked to. */
	@Query(value = "SELECT m.VanID, v.VanName FROM m_clinical_specialist_camp_mapping m"
			+ " JOIN m_van v ON v.VanID = m.VanID"
			+ " WHERE m.UserID = :userID AND m.Deleted = false"
			+ " ORDER BY v.VanName, m.VanID", nativeQuery = true)
	List<Object[]> findCampsOfDoctor(@Param("userID") Integer userID);

	/** {UserID, VanID, VanName} of the camps linked to each of these doctors. */
	@Query(value = "SELECT m.UserID, m.VanID, v.VanName FROM m_clinical_specialist_camp_mapping m"
			+ " JOIN m_van v ON v.VanID = m.VanID"
			+ " WHERE m.UserID IN (:userIDs) AND m.Deleted = false"
			+ " ORDER BY m.UserID, v.VanName, m.VanID", nativeQuery = true)
	List<Object[]> findCampsOfDoctors(@Param("userIDs") List<Integer> userIDs);

	/** {UserID, UserName, FirstName, LastName} of the active doctors linked to a camp. */
	@Query(value = "SELECT u.UserID, u.UserName, u.FirstName, u.LastName FROM m_clinical_specialist_camp_mapping m"
			+ " JOIN m_user u ON u.UserID = m.UserID"
			+ " WHERE m.VanID = :vanID AND m.Deleted = false AND u.IsClinicianSpecialist = true"
			+ " AND (u.Deleted IS NULL OR u.Deleted = false)"
			+ " ORDER BY u.FirstName, u.LastName", nativeQuery = true)
	List<Object[]> findDoctorsOfCamp(@Param("vanID") Integer vanID);
}
