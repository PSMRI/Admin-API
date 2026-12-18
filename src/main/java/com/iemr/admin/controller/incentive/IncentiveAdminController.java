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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.iemr.admin.service.incentive.IncentiveAdminService;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;

/**
 * FLW incentives of all ASHAs for the Admin UI (read only): incentive master, records with their
 * documents, ASHA-wise summary.
 */
@RestController
@RequestMapping("/incentive")
public class IncentiveAdminController {

	private static final Logger LOG = LoggerFactory.getLogger(IncentiveAdminController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

	private final IncentiveAdminService service;

	public IncentiveAdminController(IncentiveAdminService service) {
		this.service = service;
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
			+ "search, pageNo, pageSize")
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

	private String respond(String what, Supplier<Object> call) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(GSON.toJson(call.get()));
		} catch (IllegalArgumentException e) {
			response.setError(5000, e.getMessage());
		} catch (Exception e) {
			LOG.error("Unable to get " + what + ": " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}
}
