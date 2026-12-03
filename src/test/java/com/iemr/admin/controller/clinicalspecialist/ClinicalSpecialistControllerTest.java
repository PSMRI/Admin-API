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
package com.iemr.admin.controller.clinicalspecialist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iemr.admin.service.clinicalspecialist.ClinicalSpecialistCampService;

@ExtendWith(MockitoExtension.class)
class ClinicalSpecialistControllerTest {

	@Mock
	private ClinicalSpecialistCampService campService;
	@Spy
	private ObjectMapper objectMapper = new ObjectMapper();

	@InjectMocks
	private ClinicalSpecialistController controller;

	@Test
	void campsOfDoctorAreReturnedAsArray() {
		when(campService.campsOfDoctor(2526)).thenReturn(List.of(Map.of("vanID", 409, "vanName", "Stop TB Camp 409")));

		JSONObject body = new JSONObject(controller.getCampsOfDoctor(2526));

		assertEquals(200, body.getInt("statusCode"));
		assertEquals("Success", body.getString("status"));
		assertEquals(409, body.getJSONArray("data").getJSONObject(0).getInt("vanID"));
	}

	@Test
	void doctorsOfCampAreReturnedAsArray() {
		when(campService.doctorsOfCamp(409)).thenReturn(List.of(Map.of("userID", 2526, "userName", "dr.anilrao")));

		JSONObject body = new JSONObject(controller.getDoctorsOfCamp(409));

		assertEquals(200, body.getInt("statusCode"));
		assertEquals(2526, body.getJSONArray("data").getJSONObject(0).getInt("userID"));
	}

	@Test
	void refusedRequestReturns5000WithMessage() {
		when(campService.campsOfDoctor(99)).thenThrow(new IllegalArgumentException("userID is not valid"));

		JSONObject body = new JSONObject(controller.getCampsOfDoctor(99));

		assertEquals(5000, body.getInt("statusCode"));
		assertEquals("userID is not valid", body.getString("errorMessage"));
	}

	@Test
	void unexpectedErrorReturns5005WithoutDetails() {
		when(campService.doctorsOfCamp(409)).thenThrow(new RuntimeException("db connection reset"));

		JSONObject body = new JSONObject(controller.getDoctorsOfCamp(409));

		assertEquals(5005, body.getInt("statusCode"));
		assertEquals("Could not read the doctors of the camp, please try again", body.getString("errorMessage"));
	}
}
