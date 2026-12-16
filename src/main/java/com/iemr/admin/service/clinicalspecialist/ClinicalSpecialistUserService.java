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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.repo.clinicalspecialist.ClinicalSpecialistRepo;

/**
 * Clinical Specialist doctors are registered and edited with the Employee Master APIs
 * (/createNewUser, /editUserDetails). A user is a doctor when their designation is "Doctor": their extra
 * details (Remote X-ray Review PRD, FR-01 to FR-03, FR-08) are checked and kept; other users are saved
 * without them. m_user.IsClinicianSpecialist is not set here. The "Clinical Specialist" role is mapped like
 * any other role.
 */
@Service
public class ClinicalSpecialistUserService {

	@Autowired
	private ClinicalSpecialistRepo doctorRepo;

	/**
	 * Before /createNewUser saves: checks every doctor (designation "Doctor") in the request, and
	 * clears the doctor fields of the other users. Throws IllegalArgumentException listing all problems;
	 * nothing is saved then.
	 */
	public void checkNewUsers(List<M_User1> users) {
		List<String> errors = new ArrayList<>();
		Set<String> phones = new HashSet<>();
		Set<String> emails = new HashSet<>();
		for (M_User1 user : users) {
			if (!isDoctorDesignation(user.getDesignationID())) {
				clearDoctorDetails(user);
				continue;
			}
			List<String> userErrors = check(user, null);
			// Two doctors in the same request must not share a phone or email either
			if (user.getContactNo() != null && !phones.add(user.getContactNo())) {
				userErrors.add("Phone number is used by another doctor in this request");
			}
			if (user.getEmailID() != null && !emails.add(user.getEmailID().toLowerCase())) {
				userErrors.add("Email ID is used by another doctor in this request");
			}
			for (String error : userErrors) {
				errors.add(users.size() > 1 ? user.getUserName() + ": " + error : error);
			}
		}
		ClinicalSpecialistValidation.throwIfAny(errors);
	}

	/**
	 * For /editUserDetails, before the saved user is changed. The edit saves the request's designation, so
	 * that decides: a doctor's edited details are checked and the doctor fields are copied onto the saved
	 * user (fields the request leaves out keep their saved values). A user who is not a doctor after the
	 * edit is saved without doctor details.
	 */
	public void applyEdit(M_User1 request, M_User1 saved) {
		// 1. Not a doctor after the edit: no doctor details
		if (!isDoctorDesignation(request.getDesignationID())) {
			clearDoctorDetails(saved);
			return;
		}
		// 2. Doctor fields missing from the request keep their saved values
		keepSavedDoctorDetails(request, saved);

		// 3. Check the details as they will be after the edit, then copy the doctor fields
		ClinicalSpecialistValidation.throwIfAny(check(request, saved.getUserID()));
		saved.setWhatsAppNo(request.getWhatsAppNo());
		saved.setPlace(request.getPlace());
		saved.setRegistrationNo(request.getRegistrationNo());
		saved.setPlaceOfWork(request.getPlaceOfWork());
		saved.setSpecialisation(request.getSpecialisation());
	}

	/** Trims the doctor's details and returns what is wrong with them; excludeUserID is the doctor's own record. */
	private List<String> check(M_User1 user, Integer excludeUserID) {
		trimDoctorDetails(user);
		List<String> errors = new ArrayList<>();
		ClinicalSpecialistValidation.checkDetails(errors, user.getFirstName(), user.getContactNo(),
				user.getWhatsAppNo(), user.getEmailID());
		if (user.getContactNo() != null && doctorRepo.countDoctorsWithPhone(user.getContactNo(), excludeUserID) > 0) {
			errors.add("Phone number is already registered to another doctor");
		}
		if (user.getEmailID() != null && doctorRepo.countDoctorsWithEmail(user.getEmailID(), excludeUserID) > 0) {
			errors.add("Email ID is already registered to another doctor");
		}
		return errors;
	}

	/** True when the designation is "Doctor". */
	private boolean isDoctorDesignation(Integer designationID) {
		return designationID != null && doctorRepo.countDoctorDesignation(designationID) > 0;
	}

	/** Fills each doctor field the request did not send (null) with the saved value. */
	private static void keepSavedDoctorDetails(M_User1 request, M_User1 saved) {
		if (request.getWhatsAppNo() == null) {
			request.setWhatsAppNo(saved.getWhatsAppNo());
		}
		if (request.getPlace() == null) {
			request.setPlace(saved.getPlace());
		}
		if (request.getRegistrationNo() == null) {
			request.setRegistrationNo(saved.getRegistrationNo());
		}
		if (request.getPlaceOfWork() == null) {
			request.setPlaceOfWork(saved.getPlaceOfWork());
		}
		if (request.getSpecialisation() == null) {
			request.setSpecialisation(saved.getSpecialisation());
		}
	}

	private static void trimDoctorDetails(M_User1 user) {
		user.setFirstName(ClinicalSpecialistValidation.trim(user.getFirstName()));
		user.setContactNo(ClinicalSpecialistValidation.trim(user.getContactNo()));
		user.setEmailID(ClinicalSpecialistValidation.trim(user.getEmailID()));
		user.setWhatsAppNo(ClinicalSpecialistValidation.trim(user.getWhatsAppNo()));
		user.setPlace(ClinicalSpecialistValidation.trim(user.getPlace()));
		user.setRegistrationNo(ClinicalSpecialistValidation.trim(user.getRegistrationNo()));
		user.setPlaceOfWork(ClinicalSpecialistValidation.trim(user.getPlaceOfWork()));
		user.setSpecialisation(ClinicalSpecialistValidation.trim(user.getSpecialisation()));
	}

	private static void clearDoctorDetails(M_User1 user) {
		user.setWhatsAppNo(null);
		user.setPlace(null);
		user.setRegistrationNo(null);
		user.setPlaceOfWork(null);
		user.setSpecialisation(null);
	}
}
