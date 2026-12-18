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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.model.ssdsync.SsdSyncRequest;
import com.iemr.admin.service.ssdsync.SsdAshaSyncService;
import com.iemr.admin.service.ssdsync.SsdSyncException;
import com.iemr.admin.utils.CookieUtil;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.response.OutputResponse;

import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/** Sync ASHAs from the Assam SSD portal into m_User. */
@RestController
@RequestMapping("/ssd/asha")
public class SsdSyncController {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Autowired
	private SsdAshaSyncService syncService;

	@Autowired
	private JwtUtil jwtUtil;

	@Operation(summary = "SSD ASHA list for a district page, compared with m_User (who is in the system, what sync would do)")
	@GetMapping(value = "/list", headers = "Authorization", produces = "application/json")
	public String list(@RequestParam Integer distId, @RequestParam(required = false) Integer page,
			@RequestParam(required = false) Integer limit) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(syncService.preview(distId, page, limit));
		} catch (SsdSyncException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to load SSD ASHA list", e);
			response.setError(e);
		}
		return response.toString();
	}

	@Operation(summary = "Sync ASHAs: mctsIds = one / selected on a page, empty = whole page, allPages = whole district")
	@PostMapping(value = "/sync", headers = "Authorization", produces = "application/json")
	public String sync(@RequestBody SsdSyncRequest request, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(syncService.sync(request, userName(servletRequest)));
		} catch (SsdSyncException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to sync SSD ASHAs", e);
			response.setError(e);
		}
		return response.toString();
	}

	/** Logged-in username (JWT subject), saved as CreatedBy / ModifiedBy. */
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
