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

import java.util.concurrent.Callable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iemr.admin.service.clinicalspecialist.ClinicalSpecialistCampService;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;

/**
 * Admin reads the camps of Clinical Specialist doctors. Everything else uses the existing Employee Master
 * APIs: register and edit with /createNewUser and /editUserDetails (isClinicianSpecialist = true), set camps
 * with "vanIDs" on /userRoleMappings and /updateUserRoleMapping, deactivate and activate as for any user.
 *
 * Every endpoint answers HTTP 200 with the standard AMRIT body
 * {"data": ..., "statusCode": ..., "errorMessage": ..., "status": ...}, like the other Admin APIs, so the
 * Admin UI interceptor passes it to the screen:
 * <ul>
 * <li>200: success; data holds the result</li>
 * <li>5000: refused (validation, duplicate, not found, not allowed); errorMessage says why</li>
 * <li>5005: unexpected server error; details are only in the log</li>
 * </ul>
 * 5002 is never used: the Admin UI treats it as an expired session and logs the admin out.
 */
@RestController
@RequestMapping(value = "/clinicalSpecialist", headers = "Authorization", produces = MediaType.APPLICATION_JSON_VALUE)
public class ClinicalSpecialistController {
	private static final Logger logger = LoggerFactory.getLogger(ClinicalSpecialistController.class);

	@Autowired
	private ClinicalSpecialistCampService campService;

	@Autowired
	private ObjectMapper objectMapper;

	@Operation(summary = "Camps a Clinical Specialist is linked to")
	@GetMapping(value = "/camps")
	public String getCampsOfDoctor(@RequestParam("userID") Integer userID) {
		return respond("read the camps", () -> campService.campsOfDoctor(userID));
	}

	@Operation(summary = "Clinical Specialists linked to a camp")
	@GetMapping(value = "/camps/doctors")
	public String getDoctorsOfCamp(@RequestParam("vanID") Integer vanID) {
		return respond("read the doctors of the camp", () -> campService.doctorsOfCamp(vanID));
	}

	/**
	 * Runs the work and wraps its result in the AMRIT response body: 200 with the result as data,
	 * 5000 with the message when the request is refused, 5005 for anything unexpected.
	 */
	private String respond(String action, Callable<Object> work) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(objectMapper.writeValueAsString(work.call()));
		} catch (IllegalArgumentException e) {
			response.setError(OutputResponse.GENERIC_FAILURE, e.getMessage());
		} catch (Exception e) {
			logger.error("Could not {}", action, e);
			response.setError(OutputResponse.CODE_EXCEPTION, "Could not " + action + ", please try again");
		}
		return response.toString();
	}
}
