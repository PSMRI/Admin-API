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

import java.util.List;
import java.util.regex.Pattern;

import com.iemr.admin.data.clinicalspecialist.SpecialistType;

/**
 * Checks shared by doctor registration and doctor edit (Remote X-ray Review PRD, FR-01 to FR-03),
 * so both apply exactly the same rules.
 */
final class ClinicalSpecialistValidation {

	// 10-digit Indian mobile number, starting with 6, 7, 8 or 9
	private static final Pattern MOBILE = Pattern.compile("^[6-9]\\d{9}$");
	private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

	private ClinicalSpecialistValidation() {
	}

	/** Adds a message to errors for each missing or badly formatted doctor detail. */
	static void checkDetails(List<String> errors, String firstName, String contactNo, String whatsAppNo,
			String emailID, String specialistType) {
		if (isBlank(firstName)) {
			errors.add("Name is required");
		}
		if (isBlank(contactNo)) {
			errors.add("Phone number is required");
		} else if (!MOBILE.matcher(contactNo).matches()) {
			errors.add("Phone number must be a 10-digit Indian mobile number");
		}
		if (isBlank(whatsAppNo)) {
			errors.add("WhatsApp number is required");
		} else if (!MOBILE.matcher(whatsAppNo).matches()) {
			errors.add("WhatsApp number must be a 10-digit Indian mobile number");
		}
		if (isBlank(emailID)) {
			errors.add("Email ID is required");
		} else if (!EMAIL.matcher(emailID).matches()) {
			errors.add("Email ID is not valid");
		}
		if (isBlank(specialistType)) {
			errors.add("Specialist type is required");
		} else if (!isSpecialistType(specialistType)) {
			errors.add("Specialist type must be one of MEDICAL_OFFICER, CHEST_PHYSICIAN, RADIOLOGIST, OTHER");
		}
	}

	/** Throws one IllegalArgumentException listing every error, if there are any. */
	static void throwIfAny(List<String> errors) {
		if (!errors.isEmpty()) {
			throw new IllegalArgumentException(String.join("; ", errors));
		}
	}

	/** Trimmed text, or null when empty. */
	static String trim(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	static boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	static boolean isSpecialistType(String value) {
		for (SpecialistType type : SpecialistType.values()) {
			if (type.name().equals(value)) {
				return true;
			}
		}
		return false;
	}
}
