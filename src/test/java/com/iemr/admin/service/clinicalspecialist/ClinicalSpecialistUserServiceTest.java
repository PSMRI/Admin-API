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

import org.junit.jupiter.api.BeforeEach;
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

	private static final int DOCTOR = 5;
	private static final int NURSE = 7;

	@BeforeEach
	void designations() {
		when(doctorRepo.countDoctorDesignation(DOCTOR)).thenReturn(1L);
	}

	private static M_User1 doctor(String userName, String phone, String email) {
		M_User1 user = new M_User1();
		user.setUserName(userName);
		user.setDesignationID(DOCTOR);
		user.setFirstName(" Anil ");
		user.setContactNo(phone);
		user.setEmailID(email);
		user.setWhatsAppNo(" 9437012345 ");
		user.setPlace("Raipur");
		user.setRegistrationNo("NMC-1");
		user.setSpecialisation(" Chest Physician ");
		return user;
	}

	@Test
	void otherUsersAreSavedWithoutDoctorDetails() {
		M_User1 nurse = new M_User1();
		nurse.setDesignationID(NURSE);
		nurse.setWhatsAppNo("9437012345");
		nurse.setSpecialisation("Radiology");

		service.checkNewUsers(List.of(nurse));

		assertNull(nurse.getIsClinicianSpecialist());
		assertNull(nurse.getWhatsAppNo());
		assertNull(nurse.getSpecialisation());
		verify(doctorRepo, never()).countDoctorsWithPhone(any(), any());
	}

	@Test
	void validDoctorIsTrimmedAndCheckedForDuplicates() {
		M_User1 user = doctor("dr.anilrao", " 9437012345 ", "anil@example.com");

		service.checkNewUsers(List.of(user));

		assertNull(user.getIsClinicianSpecialist());
		assertEquals("Anil", user.getFirstName());
		assertEquals("9437012345", user.getContactNo());
		assertEquals("9437012345", user.getWhatsAppNo());
		assertEquals("Chest Physician", user.getSpecialisation());
		verify(doctorRepo).countDoctorsWithPhone("9437012345", null);
		verify(doctorRepo).countDoctorsWithEmail("anil@example.com", null);
	}

	@Test
	void doctorWithoutWhatsAppNumberIsAccepted() {
		M_User1 user = doctor("dr.anilrao", "9437012345", "anil@example.com");
		user.setWhatsAppNo(" ");

		service.checkNewUsers(List.of(user));

		assertNull(user.getWhatsAppNo());
	}

	@Test
	void badDetailsAreAllListed() {
		M_User1 user = doctor("dr.anilrao", "12345", "not-an-email");
		user.setPlace(" ");
		user.setSpecialisation(null);

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> service.checkNewUsers(List.of(user)));

		assertTrue(e.getMessage().contains("Phone number must be a 10-digit Indian mobile number"));
		assertTrue(e.getMessage().contains("Email ID is not valid"));
		assertFalse(e.getMessage().contains("Place"));
		assertFalse(e.getMessage().contains("Specialis"));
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
		request.setSpecialisation("Radiology");

		service.applyEdit(request, saved);

		verify(doctorRepo).countDoctorsWithPhone("9437099999", 2526);
		verify(doctorRepo).countDoctorsWithEmail("anil.new@example.com", 2526);
		assertNull(saved.getIsClinicianSpecialist());
		assertEquals("Radiology", saved.getSpecialisation());
		assertEquals("9437012345", saved.getWhatsAppNo());
		assertEquals("NMC-1", saved.getRegistrationNo());
	}

	/** A doctor as saved in m_user, with all doctor details filled. */
	private static M_User1 savedDoctor() {
		M_User1 saved = doctor("dr.anilrao", "9437012345", "anil@example.com");
		saved.setUserID(2526);
		saved.setPlaceOfWork("AIIMS Raipur");
		saved.setSpecialisation("Pulmonology");
		return saved;
	}

	/** An edit request from a screen that sends the designation but not the doctor fields. */
	private static M_User1 editWithoutDoctorFields(Integer designationID, String phone, String email) {
		M_User1 request = new M_User1();
		request.setDesignationID(designationID);
		request.setFirstName("Anil Kumar");
		request.setContactNo(phone);
		request.setEmailID(email);
		return request;
	}

	@Test
	void editOfDoctorWithoutDoctorFieldsIsStillChecked() {
		when(doctorRepo.countDoctorsWithPhone("9437022222", 2526)).thenReturn(1L);
		M_User1 saved = savedDoctor();

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
				() -> service.applyEdit(editWithoutDoctorFields(DOCTOR, "9437022222", ""), saved));

		assertTrue(e.getMessage().contains("Email ID is required"));
		assertTrue(e.getMessage().contains("Phone number is already registered to another doctor"));
	}

	@Test
	void editOfDoctorWithoutDoctorFieldsKeepsDoctorDetails() {
		M_User1 saved = savedDoctor();

		service.applyEdit(editWithoutDoctorFields(DOCTOR, "9437012345", "anil@example.com"), saved);

		verify(doctorRepo).countDoctorsWithPhone("9437012345", 2526);
		assertNull(saved.getIsClinicianSpecialist());
		assertEquals("9437012345", saved.getWhatsAppNo());
		assertEquals("Raipur", saved.getPlace());
		assertEquals("NMC-1", saved.getRegistrationNo());
		assertEquals("AIIMS Raipur", saved.getPlaceOfWork());
		assertEquals("Pulmonology", saved.getSpecialisation());
	}

	@Test
	void editOfOtherUserIsNotChecked() {
		M_User1 saved = new M_User1();
		saved.setUserID(100);

		service.applyEdit(editWithoutDoctorFields(NURSE, "12345", ""), saved);

		verify(doctorRepo, never()).countDoctorsWithPhone(any(), any());
		assertNull(saved.getIsClinicianSpecialist());
		assertNull(saved.getSpecialisation());
	}

	@Test
	void doctorWhoseDesignationChangesLosesDoctorDetails() {
		M_User1 saved = savedDoctor();
		saved.setIsClinicianSpecialist(true);

		service.applyEdit(editWithoutDoctorFields(NURSE, "12345", ""), saved);

		verify(doctorRepo, never()).countDoctorsWithPhone(any(), any());
		assertTrue(saved.getIsClinicianSpecialist());
		assertNull(saved.getWhatsAppNo());
		assertNull(saved.getSpecialisation());
	}
}
