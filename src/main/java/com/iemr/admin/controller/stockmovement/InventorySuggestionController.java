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
package com.iemr.admin.controller.stockmovement;

import java.util.function.BiFunction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.indent.IndentUserResolver;
import com.iemr.admin.service.inventoryreport.InventorySuggestionService;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Smart Inventory Suggestions: read-only answers for the admin's stores (same session token and
 * {data, statusCode, errorMessage, status} envelope as the Indent API). Body: serviceID (required),
 * storeIds (optional, default all stores in scope; a store outside scope is 403), pageNo, pageSize.
 */
@RestController
@RequestMapping("/inventory/suggestions")
public class InventorySuggestionController {

	private static final Logger LOG = LoggerFactory.getLogger(InventorySuggestionController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private final StockSupport support;
	private final IndentUserResolver users;
	private final InventorySuggestionService suggestions;

	public InventorySuggestionController(StockSupport support, IndentUserResolver users,
			InventorySuggestionService suggestions) {
		this.support = support;
		this.users = users;
		this.suggestions = suggestions;
	}

	@Operation(summary = "Running out soon: days of stock left and quantity to order per item and store "
			+ "{serviceID, storeIds?, severity?: [CRITICAL, WARNING, WATCH], pageNo, pageSize}")
	@PostMapping(value = "/daysOfStock", headers = "Authorization", produces = "application/json")
	public String daysOfStock(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, suggestions::daysOfStock);
	}

	@Operation(summary = "Send first against an indent: open indent lines a soon-expiring batch of the approver's "
			+ "store can fill (FEFO) {serviceID, storeIds?, expiryWithinDays?, pageNo, pageSize}")
	@PostMapping(value = "/rebalance", headers = "Authorization", produces = "application/json")
	public String rebalance(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, suggestions::rebalance);
	}

	@Operation(summary = "Expiring soon: batches expiring within withinDays (default 90), onIndent when an indent "
			+ "can take them {serviceID, storeIds?, withinDays?, pageNo, pageSize}")
	@PostMapping(value = "/expiringStock", headers = "Authorization", produces = "application/json")
	public String expiringStock(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, suggestions::expiringStock);
	}

	@Operation(summary = "Today's tasks, most urgent first {serviceID}")
	@PostMapping(value = "/myTasks", headers = "Authorization", produces = "application/json")
	public String myTasks(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, suggestions::myTasks);
	}

	@Operation(summary = "Header numbers: tasksToday, itemsRunningOut7Days, expirySavedThisMonth {serviceID}")
	@PostMapping(value = "/summary", headers = "Authorization", produces = "application/json")
	public String summary(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, suggestions::summary);
	}

	private String run(HttpServletRequest request, String body, BiFunction<StockContext, JsonObject, Object> action) {
		OutputResponse response = new OutputResponse();
		try {
			JsonObject json = parse(body);
			Integer serviceId = StockSupport.integer(json, "serviceID");
			if (serviceId == null) {
				throw StockException.invalid("serviceID is required");
			}
			Integer usrMappingId = StockSupport.integer(json, "usrMappingID");
			Integer psm = StockSupport.integer(json, "providerServiceMapID");
			if (usrMappingId == null && psm == null) {
				psm = suggestions.providerServiceMapFor(users.userId(request), serviceId);
			}
			StockContext ctx = support.context(request, usrMappingId, psm, true);
			response.setResponse(GSON.toJson(action.apply(ctx, json)));
		} catch (StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: e.getStatusCode() == IndentException.FORBIDDEN ? StockException.FORBIDDEN : StockException.VALIDATION,
					e.getMessage());
		} catch (IllegalArgumentException e) {
			response.setError(StockException.VALIDATION, e.getMessage());
		} catch (Exception e) {
			LOG.error("Inventory suggestions failed: " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}

	private static JsonObject parse(String body) {
		if (body == null || body.isBlank()) {
			return new JsonObject();
		}
		try {
			return JsonParser.parseString(body).getAsJsonObject();
		} catch (RuntimeException e) {
			throw StockException.invalid("The request body must be a JSON object");
		}
	}
}
