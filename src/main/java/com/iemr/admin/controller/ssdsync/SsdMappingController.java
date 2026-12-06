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
package com.iemr.admin.controller.ssdsync;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.model.ssdsync.SsdMapRequest;
import com.iemr.admin.service.ssdsync.SsdMappingService;
import com.iemr.admin.service.ssdsync.SsdSyncException;
import com.iemr.admin.utils.CookieUtil;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.response.OutputResponse;

import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/** Auto work location + ASHA supervisor mapping from the SSD lists. */
@RestController
@RequestMapping("/ssd/mapping")
public class SsdMappingController {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Autowired
	private SsdMappingService mappingService;

	@Autowired
	private JwtUtil jwtUtil;

	@Operation(summary = "Preview SSD work location mapping (source ASHA / ANM, district, service line, roles)")
	@PostMapping(value = "/preview", headers = "Authorization", produces = "application/json")
	public String preview(@RequestBody SsdMapRequest request) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(mappingService.preview(request));
		} catch (SsdSyncException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to preview SSD mapping", e);
			response.setError(e);
		}
		return response.toString();
	}

	@Operation(summary = "Apply SSD work location mapping (ssdIds = selected rows, empty = all that can be mapped)")
	@PostMapping(value = "/apply", headers = "Authorization", produces = "application/json")
	public String apply(@RequestBody SsdMapRequest request, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(mappingService.apply(request, userName(servletRequest),
					servletRequest.getHeader("Authorization")));
		} catch (SsdSyncException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to apply SSD mapping", e);
			response.setError(e);
		}
		return response.toString();
	}

	private String userName(HttpServletRequest request) {
		String token = CookieUtil.getJwtTokenFromCookie(request);
		if (token == null || token.isBlank()) {
			token = request.getHeader("Jwttoken");
		}
		if (token == null || token.isBlank()) {
			return null;
		}
		Claims claims = jwtUtil.validateToken(token);
		return claims == null ? null : claims.getSubject();
	}
}
