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
package com.iemr.admin.controller.inventoryreport;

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
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockLookupService;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * G1: reports built from t_stock_ledger (every stock movement writes there), so camp issues and
 * returns, receipts and local purchases are counted.
 */
@RestController
@RequestMapping("/inventoryReport")
public class InventoryConsumptionReportController {

	private static final Logger LOG = LoggerFactory.getLogger(InventoryConsumptionReportController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private final StockSupport support;
	private final StockLookupService lookups;

	public InventoryConsumptionReportController(StockSupport support, StockLookupService lookups) {
		this.support = support;
		this.lookups = lookups;
	}

	@Operation(summary = "G1 Consumption Report: camp issues - returns by state, district, Block / TU, camp, item, month")
	@PostMapping(value = "/consumption", headers = "Authorization", produces = "application/json")
	public String consumption(@RequestBody(required = false) String body, HttpServletRequest request) {
		OutputResponse response = new OutputResponse();
		try {
			JsonObject json = body == null || body.isBlank() ? new JsonObject()
					: JsonParser.parseString(body).getAsJsonObject();
			Integer usrMappingId = StockSupport.integer(json, "usrMappingID");
			if (usrMappingId == null) {
				usrMappingId = StockSupport.integer(json, "usrMappingId");
			}
			StockContext ctx = support.context(request, usrMappingId,
					StockSupport.integer(json, "providerServiceMapID"), true);
			response.setResponse(GSON.toJson(lookups.getConsumptionReport(ctx, json)));
		} catch (StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: e.getStatusCode() == IndentException.FORBIDDEN ? StockException.FORBIDDEN
							: StockException.VALIDATION, e.getMessage());
		} catch (IllegalArgumentException | IllegalStateException e) {
			response.setError(StockException.VALIDATION, e.getMessage());
		} catch (Exception e) {
			LOG.error("Consumption report failed: " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}
}
