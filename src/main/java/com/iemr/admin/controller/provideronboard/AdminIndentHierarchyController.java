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
package com.iemr.admin.controller.provideronboard;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.GsonBuilder;
import com.iemr.admin.service.provideronboard.AdminIndentHierarchyService;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;

@RestController
@RequestMapping("/indent")
public class AdminIndentHierarchyController {

	private final Logger logger = LoggerFactory.getLogger(AdminIndentHierarchyController.class);

	@Autowired
	private AdminIndentHierarchyService adminIndentHierarchyService;

	@Operation(summary = "Raise Indent: my name, locations and stores, and the admin(s) + store(s) one level above "
			+ "(Block -> District -> State -> National), from Provider Admin - Provider Mapping")
	@GetMapping(value = "/adminHierarchy", headers = "Authorization", produces = { "application/json" })
	public String getAdminHierarchy(@RequestParam("userID") Integer userID,
			@RequestParam(value = "serviceID", required = false) Integer serviceID) {
		OutputResponse response = new OutputResponse();
		try {
			Map<String, Object> data = adminIndentHierarchyService.getIndentHierarchy(userID, serviceID);
			response.setResponse(new GsonBuilder().serializeNulls().create().toJson(data));
		} catch (IllegalArgumentException e) {
			response.setError(5000, e.getMessage());
		} catch (Exception e) {
			logger.error("getting admin indent hierarchy failed with exception " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}
}
