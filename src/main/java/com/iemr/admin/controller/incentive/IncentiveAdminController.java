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
package com.iemr.admin.controller.incentive;

import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.iemr.admin.service.incentive.IncentiveAdminService;
import com.iemr.admin.service.incentive.IncentiveMasterEditService;
import com.iemr.admin.service.incentive.IncentiveSsdService;
import com.iemr.admin.utils.CookieUtil;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.response.OutputResponse;

import io.jsonwebtoken.Claims;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * FLW incentives of all ASHAs for the Admin UI: incentive master, records with their documents,
 * ASHA-wise summary (read only), and the master vs the SSD portal activity list (set SSD code,
 * add an SSD activity).
 */
@RestController
@RequestMapping("/incentive")
public class IncentiveAdminController {

	private static final Logger LOG = LoggerFactory.getLogger(IncentiveAdminController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

	private final IncentiveAdminService service;
	private final IncentiveSsdService ssdService;
	private final IncentiveMasterEditService editService;
	private final JwtUtil jwtUtil;

	public IncentiveAdminController(IncentiveAdminService service, IncentiveSsdService ssdService,
			IncentiveMasterEditService editService, JwtUtil jwtUtil) {
		this.service = service;
		this.ssdService = ssdService;
		this.editService = editService;
		this.jwtUtil = jwtUtil;
	}

	@Operation(summary = "Incentive screen filter options: states, districts, groups, activities, approval statuses")
	@GetMapping(value = "/filters", headers = "Authorization", produces = "application/json")
	public String filters() {
		return respond("incentive filters", service::filters);
	}

	@Operation(summary = "Incentive master (m_incentive_activity) with record count and amount; "
			+ "params: stateCode, group, search, includeDeleted")
	@GetMapping(value = "/master", headers = "Authorization", produces = "application/json")
	public String master(@RequestParam Map<String, String> params) {
		return respond("incentive master", () -> service.master(params));
	}

	@Operation(summary = "Incentive records of all ASHAs, newest first; params: stateId, districtId, ashaId, "
			+ "activityId, group, fromDate, toDate (yyyy-MM-dd), approvalStatus, isEligible, isClaimed, hasDoc, "
			+ "search, ashaName, pageNo, pageSize")
	@GetMapping(value = "/records", headers = "Authorization", produces = "application/json")
	public String records(@RequestParam Map<String, String> params) {
		return respond("incentive records", () -> service.records(params));
	}

	@Operation(summary = "ASHA-wise incentive summary (records, amount, eligible, with document, approval); "
			+ "same filters as /records")
	@GetMapping(value = "/ashaSummary", headers = "Authorization", produces = "application/json")
	public String ashaSummary(@RequestParam Map<String, String> params) {
		return respond("incentive ASHA summary", () -> service.ashaSummary(params));
	}

	@Operation(summary = "Documents (images / files) of one incentive record, with the record")
	@GetMapping(value = "/records/{recordId}/docs", headers = "Authorization", produces = "application/json")
	public String docs(@PathVariable("recordId") Long recordId) {
		return respond("incentive documents", () -> service.docs(recordId));
	}

	@Operation(summary = "Incentive master vs SSD portal activity list (SSD activity_id = state_activity_code); "
			+ "param: stateCode (default 5)")
	@GetMapping(value = "/ssd/compare", headers = "Authorization", produces = "application/json")
	public String ssdCompare(@RequestParam(required = false) Integer stateCode) {
		return respond("SSD activity comparison", () -> ssdService.compare(stateCode));
	}

	@Operation(summary = "Set the SSD code (state_activity_code) of an incentive activity: {activityId, ssdActivityId}")
	@PostMapping(value = "/ssd/updateCode", headers = "Authorization", produces = "application/json")
	public String ssdUpdateCode(@RequestBody Map<String, Object> body, HttpServletRequest request) {
		return respond("SSD code update", () -> ssdService.updateCode(
				body.get("activityId") == null ? null : Long.valueOf(body.get("activityId").toString().split("\\.")[0]),
				body.get("ssdActivityId") == null ? null
						: Integer.valueOf(body.get("ssdActivityId").toString().split("\\.")[0]),
				userName(request)));
	}

	@Operation(summary = "Edit one incentive master activity: {id, and any of activityName, description, rate, "
			+ "paymentParameter, groupName, groupCategoryName, fmrCode, fmrCodeOld, stateActivityCode, "
			+ "isDefaultActivity, isDeleted}; only the fields sent are changed")
	@PostMapping(value = "/master/update", headers = "Authorization", produces = "application/json")
	public String masterUpdate(@RequestBody Map<String, Object> body, HttpServletRequest request) {
		return respond("incentive master update", () -> editService.update(body, userName(request)));
	}

	@Operation(summary = "Add an SSD activity to the incentive master: {ssdActivityId, activityName, description, "
			+ "groupName, stateCode, rate, paymentParameter}")
	@PostMapping(value = "/ssd/add", headers = "Authorization", produces = "application/json")
	public String ssdAdd(@RequestBody Map<String, Object> body, HttpServletRequest request) {
		return respond("SSD activity add", () -> ssdService.add(body, userName(request)));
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

	private String respond(String what, Supplier<Object> call) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(GSON.toJson(call.get()));
		} catch (IllegalArgumentException | IllegalStateException e) {
			response.setError(5000, e.getMessage());
		} catch (Exception e) {
			LOG.error("Unable to get " + what + ": " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}
}
