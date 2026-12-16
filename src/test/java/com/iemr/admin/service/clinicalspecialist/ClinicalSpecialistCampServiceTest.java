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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import com.iemr.admin.data.clinicalspecialist.ClinicalSpecialistCampMapping;
import com.iemr.admin.data.employeemaster.M_UserServiceRoleMapping2;
import com.iemr.admin.repo.clinicalspecialist.ClinicalSpecialistCampMappingRepo;
import com.iemr.admin.service.stoptbteam.StopTBTeamService;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ClinicalSpecialistCampServiceTest {

	private static final int ROLE_ID = 87;

	@Mock
	private ClinicalSpecialistCampMappingRepo campRepo;
	@Mock
	private StopTBTeamService stopTBTeamService;

	@InjectMocks
	private ClinicalSpecialistCampService campService;

	@BeforeEach
	void setUp() {
		when(campRepo.countClinicalSpecialistRole(ROLE_ID)).thenReturn(1L);
		when(campRepo.countDoctor(2526)).thenReturn(1L);
	}

	/** The doctor's Clinical Specialist role row on Stop TB line 1728, with these camps. */
	private static M_UserServiceRoleMapping2 roleRow(List<Integer> vanIDs) {
		M_UserServiceRoleMapping2 row = new M_UserServiceRoleMapping2();
		row.setUserID(2526);
		row.setRoleID(ROLE_ID);
		row.setProviderServiceMapID(1728);
		row.setVanIDs(vanIDs);
		return row;
	}

	private static ClinicalSpecialistCampMapping camp(int vanID, boolean deleted) {
		ClinicalSpecialistCampMapping camp = new ClinicalSpecialistCampMapping();
		camp.setUserID(2526);
		camp.setVanID(vanID);
		camp.setDeleted(deleted);
		return camp;
	}

	@Test
	void rowWithoutVanIDsIsNotChecked() {
		campService.checkCamps(roleRow(null));

		verify(campRepo, never()).countClinicalSpecialistRole(any());
		verify(stopTBTeamService, never()).validateTeam(any(), any());
	}

	@Test
	void everyCampIsCheckedAgainstTheServiceLine() {
		campService.checkCamps(roleRow(List.of(409, 410, 409)));

		verify(stopTBTeamService).validateTeam(1728, 409);
		verify(stopTBTeamService).validateTeam(1728, 410);
	}

	@Test
	void campsAreRefusedForOtherRolesUsersAndTeams() {
		M_UserServiceRoleMapping2 row = roleRow(List.of(409));
		row.setRoleID(5);
		row.setUserID(99);
		row.setVanID(409);

		IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> campService.checkCamps(row));

		assertEquals("Camps (vanIDs) can only be given for the Clinical Specialist role; "
				+ "User 99 does not have the Doctor designation; "
				+ "A Clinical Specialist is linked to camps (vanIDs), not to a team (vanID)", e.getMessage());
		verify(stopTBTeamService, never()).validateTeam(any(), any());
	}

	@Test
	void wrongCampIsRefused() {
		doThrow(new IllegalArgumentException("Team 999 is not an active MMU van"))
				.when(stopTBTeamService).validateTeam(1728, 999);

		assertThrows(IllegalArgumentException.class, () -> campService.checkCamps(roleRow(List.of(409, 999))));
	}

	@Test
	void savedCampsReplaceTheDoctorsCamps() {
		ClinicalSpecialistCampMapping kept = camp(409, false);
		ClinicalSpecialistCampMapping dropped = camp(411, false);
		ClinicalSpecialistCampMapping relinked = camp(410, true);
		when(campRepo.findByUserIDAndDeletedFalse(2526)).thenReturn(List.of(kept, dropped));
		when(campRepo.findByUserIDAndVanID(2526, 409)).thenReturn(kept);
		when(campRepo.findByUserIDAndVanID(2526, 410)).thenReturn(relinked);

		campService.saveCamps(roleRow(List.of(409, 410, 412)), "HWCTMAdmin");

		assertTrue(dropped.getDeleted());
		assertFalse(kept.getDeleted());
		assertFalse(relinked.getDeleted());
		assertEquals("HWCTMAdmin", relinked.getModifiedBy());
		ArgumentCaptor<ClinicalSpecialistCampMapping> saved = ArgumentCaptor.forClass(ClinicalSpecialistCampMapping.class);
		verify(campRepo, org.mockito.Mockito.times(3)).save(saved.capture());
		ClinicalSpecialistCampMapping created = saved.getAllValues().get(2);
		assertEquals(412, created.getVanID());
		assertEquals("HWCTMAdmin", created.getCreatedBy());
	}

	@Test
	void rowWithoutVanIDsLeavesCampsAlone() {
		campService.saveCamps(roleRow(null), "HWCTMAdmin");

		verify(campRepo, never()).save(any());
	}

	@Test
	void removingTheRoleUnlinksAllCamps() {
		ClinicalSpecialistCampMapping linked = camp(409, false);
		when(campRepo.findByUserIDAndDeletedFalse(2526)).thenReturn(List.of(linked));

		campService.unlinkCampsOfRemovedRole(roleRow(null), "HWCTMAdmin");

		assertTrue(linked.getDeleted());
	}

	@Test
	void removingAnotherRoleKeepsCamps() {
		M_UserServiceRoleMapping2 row = roleRow(null);
		row.setRoleID(5);

		campService.unlinkCampsOfRemovedRole(row, "HWCTMAdmin");

		verify(campRepo, never()).findByUserIDAndDeletedFalse(any());
	}

	@Test
	void changingTheRoleAwayFromClinicalSpecialistUnlinksAllCamps() {
		ClinicalSpecialistCampMapping linked = camp(409, false);
		when(campRepo.findByUserIDAndDeletedFalse(2526)).thenReturn(List.of(linked));

		campService.unlinkCampsIfRoleChanged(2526, ROLE_ID, 5, "HWCTMAdmin");

		assertTrue(linked.getDeleted());
		assertEquals("HWCTMAdmin", linked.getModifiedBy());
	}

	@Test
	void keepingTheClinicalSpecialistRoleKeepsCamps() {
		campService.unlinkCampsIfRoleChanged(2526, ROLE_ID, ROLE_ID, "HWCTMAdmin");

		verify(campRepo, never()).findByUserIDAndDeletedFalse(any());
	}

	@Test
	void changingAnotherRoleKeepsCamps() {
		campService.unlinkCampsIfRoleChanged(2526, 5, 6, "HWCTMAdmin");

		verify(campRepo, never()).findByUserIDAndDeletedFalse(any());
	}

	@Test
	void doctorWithClinicalSpecialistRoleIsMarked() {
		campService.markDoctor(roleRow(null));

		verify(campRepo).markClinicianSpecialist(2526);
	}

	@Test
	void otherRoleOrNonDoctorIsNotMarked() {
		M_UserServiceRoleMapping2 otherRole = roleRow(null);
		otherRole.setRoleID(5);
		M_UserServiceRoleMapping2 nurse = roleRow(null);
		nurse.setUserID(99);

		campService.markDoctor(otherRole);
		campService.markDoctor(nurse);

		verify(campRepo, never()).markClinicianSpecialist(any());
	}

	@Test
	void campsOfDoctorsAreGroupedByDoctor() {
		List<Object[]> rows = new ArrayList<>();
		rows.add(new Object[] { 2526, 409, "Bagidora Van2" });
		rows.add(new Object[] { 2526, 410, "Van 410" });
		when(campRepo.findCampsOfDoctors(anyList())).thenReturn(rows);

		Map<Integer, List<Map<String, Object>>> camps = campService.campsOfDoctors(List.of(2526));

		assertEquals(2, camps.get(2526).size());
		assertEquals(409, camps.get(2526).get(0).get("vanID"));
		assertEquals("Bagidora Van2", camps.get(2526).get(0).get("vanName"));
	}
}
