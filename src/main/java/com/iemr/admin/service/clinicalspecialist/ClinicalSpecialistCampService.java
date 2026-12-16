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
package com.iemr.admin.service.clinicalspecialist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.clinicalspecialist.ClinicalSpecialistCampMapping;
import com.iemr.admin.data.employeemaster.M_UserServiceRoleMapping2;
import com.iemr.admin.repo.clinicalspecialist.ClinicalSpecialistCampMappingRepo;
import com.iemr.admin.service.stoptbteam.StopTBTeamService;

/**
 * Camps of Clinical Specialist doctors (Remote X-ray Review PRD, FR-06). A camp is a Stop TB team van; a
 * doctor can have many camps and a camp many doctors. Admin sends the camps as "vanIDs" on the doctor's
 * "Clinical Specialist" role in the Employee Master role mapping APIs (/userRoleMappings,
 * /updateUserRoleMapping); they are kept in m_clinical_specialist_camp_mapping, not on the role row.
 */
@Service
public class ClinicalSpecialistCampService {
	private static final Logger logger = LoggerFactory.getLogger(ClinicalSpecialistCampService.class);

	@Autowired
	private ClinicalSpecialistCampMappingRepo campRepo;

	@Autowired
	private StopTBTeamService stopTBTeamService;

	/**
	 * Before a role row is saved: when it carries vanIDs, checks that the role is "Clinical Specialist",
	 * the user's designation is "Doctor", the row has no single Stop TB team (vanID), and every camp is an
	 * active team van in the line's state. Throws IllegalArgumentException; nothing should be saved then.
	 */
	public void checkCamps(M_UserServiceRoleMapping2 mapping) {
		if (mapping.getVanIDs() == null) {
			return;
		}
		List<String> errors = new ArrayList<>();
		if (mapping.getRoleID() == null || campRepo.countClinicalSpecialistRole(mapping.getRoleID()) == 0) {
			errors.add("Camps (vanIDs) can only be given for the Clinical Specialist role");
		}
		if (mapping.getUserID() == null || campRepo.countDoctor(mapping.getUserID()) == 0) {
			errors.add("User " + mapping.getUserID() + " does not have the Doctor designation");
		}
		if (mapping.getVanID() != null) {
			errors.add("A Clinical Specialist is linked to camps (vanIDs), not to a team (vanID)");
		}
		if (mapping.getVanIDs().stream().anyMatch(vanID -> vanID == null)) {
			errors.add("vanIDs must not contain empty values");
		}
		ClinicalSpecialistValidation.throwIfAny(errors);

		for (Integer vanID : new LinkedHashSet<>(mapping.getVanIDs())) {
			stopTBTeamService.validateTeam(mapping.getProviderServiceMapID(), vanID);
		}
	}

	/**
	 * After the role row is saved: when it carries vanIDs, they become the doctor's camps. New camps are
	 * linked (or linked again), camps not in the list are unlinked; an empty list unlinks all.
	 */
	@Transactional(rollbackFor = Exception.class)
	public void saveCamps(M_UserServiceRoleMapping2 mapping, String by) {
		if (mapping.getVanIDs() == null) {
			return;
		}
		Integer userID = mapping.getUserID();
		Set<Integer> vanIDs = new LinkedHashSet<>(mapping.getVanIDs());

		for (ClinicalSpecialistCampMapping linked : campRepo.findByUserIDAndDeletedFalse(userID)) {
			if (!vanIDs.contains(linked.getVanID())) {
				unlink(linked, by);
			}
		}
		for (Integer vanID : vanIDs) {
			ClinicalSpecialistCampMapping camp = campRepo.findByUserIDAndVanID(userID, vanID);
			if (camp == null) {
				camp = new ClinicalSpecialistCampMapping();
				camp.setUserID(userID);
				camp.setVanID(vanID);
				camp.setDeleted(false);
				camp.setCreatedBy(by);
				campRepo.save(camp);
			} else if (Boolean.TRUE.equals(camp.getDeleted())) {
				camp.setDeleted(false);
				camp.setModifiedBy(by);
				campRepo.save(camp);
			}
		}
		logger.info("Clinical Specialist {} camps set to {} by {}", userID, vanIDs, by);
	}

	/**
	 * After an active role row is saved: when the role is "Clinical Specialist" and the user's designation is
	 * "Doctor", the user is marked as a Clinical Specialist (m_user.IsClinicianSpecialist = 1). Other rows
	 * change nothing.
	 */
	@Transactional(rollbackFor = Exception.class)
	public void markDoctor(M_UserServiceRoleMapping2 mapping) {
		Integer userID = mapping.getUserID();
		if (userID == null || mapping.getRoleID() == null
				|| campRepo.countClinicalSpecialistRole(mapping.getRoleID()) == 0) {
			return;
		}
		if (campRepo.countDoctor(userID) == 0) {
			return;
		}
		if (campRepo.markClinicianSpecialist(userID) > 0) {
			logger.info("User {} marked as Clinical Specialist", userID);
		}
	}

	/** When a "Clinical Specialist" role row is removed, the doctor is unlinked from all camps. */
	@Transactional(rollbackFor = Exception.class)
	public void unlinkCampsOfRemovedRole(M_UserServiceRoleMapping2 mapping, String by) {
		if (mapping.getUserID() == null || mapping.getRoleID() == null
				|| campRepo.countClinicalSpecialistRole(mapping.getRoleID()) == 0) {
			return;
		}
		for (ClinicalSpecialistCampMapping linked : campRepo.findByUserIDAndDeletedFalse(mapping.getUserID())) {
			unlink(linked, by);
		}
		logger.info("Clinical Specialist {} unlinked from all camps (role removed) by {}", mapping.getUserID(), by);
	}

	/**
	 * When an active role row changes from Clinical Specialist to another role, the doctor is
	 * unlinked from all camps. A change to another line's Clinical Specialist role keeps them.
	 */
	@Transactional(rollbackFor = Exception.class)
	public void unlinkCampsIfRoleChanged(Integer userID, Integer roleBeforeEdit, Integer roleAfterEdit, String by) {
		// 1. Role not changed, or it was not Clinical Specialist before: nothing to do
		if (userID == null || roleBeforeEdit == null || roleBeforeEdit.equals(roleAfterEdit)
				|| campRepo.countClinicalSpecialistRole(roleBeforeEdit) == 0) {
			return;
		}
		// 2. Still a Clinical Specialist after the edit: camps stay
		if (roleAfterEdit != null && campRepo.countClinicalSpecialistRole(roleAfterEdit) > 0) {
			return;
		}
		// 3. No longer a Clinical Specialist: unlink every camp
		for (ClinicalSpecialistCampMapping linked : campRepo.findByUserIDAndDeletedFalse(userID)) {
			unlink(linked, by);
		}
		logger.info("Clinical Specialist {} unlinked from all camps (role changed) by {}", userID, by);
	}

	/** [{vanID, vanName}] of the camps the doctor is linked to. */
	public List<Map<String, Object>> campsOfDoctor(Integer userID) {
		List<Map<String, Object>> camps = new ArrayList<>();
		for (Object[] row : campRepo.findCampsOfDoctor(userID)) {
			camps.add(camp(row[0], row[1]));
		}
		return camps;
	}

	/** userID -> [{vanID, vanName}], in one query for all the doctors. */
	public Map<Integer, List<Map<String, Object>>> campsOfDoctors(List<Integer> userIDs) {
		Map<Integer, List<Map<String, Object>>> camps = new LinkedHashMap<>();
		if (userIDs.isEmpty()) {
			return camps;
		}
		for (Object[] row : campRepo.findCampsOfDoctors(userIDs)) {
			camps.computeIfAbsent(((Number) row[0]).intValue(), id -> new ArrayList<>()).add(camp(row[1], row[2]));
		}
		return camps;
	}

	/** [{userID, userName, firstName, lastName}] of the active doctors linked to the camp. */
	public List<Map<String, Object>> doctorsOfCamp(Integer vanID) {
		List<Map<String, Object>> doctors = new ArrayList<>();
		for (Object[] row : campRepo.findDoctorsOfCamp(vanID)) {
			Map<String, Object> doctor = new LinkedHashMap<>();
			doctor.put("userID", row[0]);
			doctor.put("userName", row[1]);
			doctor.put("firstName", row[2]);
			doctor.put("lastName", row[3]);
			doctors.add(doctor);
		}
		return doctors;
	}

	private void unlink(ClinicalSpecialistCampMapping camp, String by) {
		camp.setDeleted(true);
		camp.setModifiedBy(by);
		campRepo.save(camp);
	}

	private static Map<String, Object> camp(Object vanID, Object vanName) {
		Map<String, Object> camp = new LinkedHashMap<>();
		camp.put("vanID", vanID == null ? null : ((Number) vanID).intValue());
		camp.put("vanName", vanName);
		return camp;
	}
}
