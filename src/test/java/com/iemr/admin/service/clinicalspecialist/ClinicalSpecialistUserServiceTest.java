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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.repo.clinicalspecialist.ClinicalSpecialistRepo;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ClinicalSpecialistUserServiceTest {

	@Mock
	private ClinicalSpecialistRepo doctorRepo;

	@InjectMocks
	private ClinicalSpecialistUserService service;

	private static M_User1 doctor(String userName, String phone, String email) {
		M_User1 user = new M_User1();
		user.setUserName(userName);
		user.setIsClinicianSpecialist(true);
		user.setFirstName(" Anil ");
		user.setContactNo(phone);
		user.setEmailID(email);
		user.setWhatsAppNo(" 9437012345 ");
		user.setPlace("Raipur");
		user.setRegistrationNo("NMC-1");
		user.setSpecialistType("CHEST_PHYSICIAN");
		return user;
	}

	@Test
	void otherUsersAreSavedWithoutDoctorDetails() {
		M_User1 nurse = new M_User1();
		nurse.setWhatsAppNo("9437012345");
		nurse.setSpecialistType("RADIOLOGIST");

		service.checkNewUsers(List.of(nurse));

		assertFalse(nurse.getIsClinicianSpecialist());
		assertNull(nurse.getWhatsAppNo());
		assertNull(nurse.getSpecialistType());
		verify(doctorRepo, never()).countDoctorsWithPhone(any(), any());
	}

	@Test
	void validDoctorIsTrimmedAndCheckedForDuplicates() {
		M_User1 user = doctor("dr.anilrao", " 9437012345 ", "anil@example.com");

		service.checkNewUsers(List.of(user));

		assertEquals("Anil", user.getFirstName());
		assertEquals("9437012345", user.getContactNo());
		assertEquals("9437012345", user.getWhatsAppNo());
		verify(doctorRepo).countDoctorsWithPhone("9437012345", null);
		verify(doctorRepo).countDoctorsWithEmail("anil@example.com", null);
	}

	@Test
	void badDetailsAreAllListed() {
		M_User1 user = doctor("dr.anilrao", "12345", "not-an-email");
		user.setPlace(" ");
		user.setSpecialistType("SURGEON");

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> service.checkNewUsers(List.of(user)));

		assertTrue(e.getMessage().contains("Phone number must be a 10-digit Indian mobile number"));
		assertTrue(e.getMessage().contains("Email ID is not valid"));
		assertFalse(e.getMessage().contains("Place"));
		assertTrue(e.getMessage().contains("Specialist type must be one of"));
	}

	@Test
	void phoneOfAnotherDoctorIsRefused() {
		when(doctorRepo.countDoctorsWithPhone("9437012345", null)).thenReturn(1L);

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> service.checkNewUsers(List.of(doctor("dr.anilrao", "9437012345", "anil@example.com"))));

		assertEquals("Phone number is already registered to another doctor", e.getMessage());
	}

	@Test
	void twoDoctorsInOneRequestCannotShareContacts() {
		M_User1 first = doctor("dr.one", "9437012345", "same@example.com");
		M_User1 second = doctor("dr.two", "9437012345", "SAME@example.com");

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> service.checkNewUsers(List.of(first, second)));

		assertEquals("dr.two: Phone number is used by another doctor in this request; "
				+ "dr.two: Email ID is used by another doctor in this request", e.getMessage());
	}

	@Test
	void editOfDoctorCopiesDetailsAndExcludesOwnRecord() {
		M_User1 saved = new M_User1();
		saved.setUserID(2526);
		M_User1 request = doctor("dr.anilrao", "9437099999", "anil.new@example.com");
		request.setSpecialistType("RADIOLOGIST");

		service.applyEdit(request, saved);

		verify(doctorRepo).countDoctorsWithPhone("9437099999", 2526);
		verify(doctorRepo).countDoctorsWithEmail("anil.new@example.com", 2526);
		assertTrue(saved.getIsClinicianSpecialist());
		assertEquals("RADIOLOGIST", saved.getSpecialistType());
		assertEquals("9437012345", saved.getWhatsAppNo());
		assertEquals("NMC-1", saved.getRegistrationNo());
	}

	@Test
	void editWithoutFlagLeavesDoctorDetails() {
		M_User1 saved = new M_User1();
		saved.setIsClinicianSpecialist(true);
		saved.setSpecialistType("RADIOLOGIST");

		service.applyEdit(new M_User1(), saved);

		assertTrue(saved.getIsClinicianSpecialist());
		assertEquals("RADIOLOGIST", saved.getSpecialistType());
	}
}
