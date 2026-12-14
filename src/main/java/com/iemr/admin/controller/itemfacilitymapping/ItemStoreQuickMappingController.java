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
package com.iemr.admin.controller.itemfacilitymapping;

import java.util.function.Function;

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
import com.iemr.admin.service.itemfacilitymapping.ItemStoreQuickMappingService;
import com.iemr.admin.service.itemfacilitymapping.ItemStoreQuickMappingService.MappingException;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/** One-screen Item to Store mapping (medicines and consumables) for the Admin UI. */
@RestController
@RequestMapping("/itemStoreMapping")
public class ItemStoreQuickMappingController {

	private static final Logger LOG = LoggerFactory.getLogger(ItemStoreQuickMappingController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();
	private static final int VALIDATION = 5000;
	private static final int UNAUTHORIZED = 5002;

	private final ItemStoreQuickMappingService service;
	private final IndentUserResolver userResolver;

	public ItemStoreQuickMappingController(ItemStoreQuickMappingService service, IndentUserResolver userResolver) {
		this.service = service;
		this.userResolver = userResolver;
	}

	@Operation(summary = "Stores of a service line (its state), with level from the facility type")
	@PostMapping(value = "/stores", headers = "Authorization", produces = "application/json")
	public String stores(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, json -> service.getStores(json));
	}

	@Operation(summary = "Items of a service line with their mapping and threshold for one store")
	@PostMapping(value = "/items", headers = "Authorization", produces = "application/json")
	public String items(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, json -> service.getItems(json));
	}

	@Operation(summary = "Save ticks: items[] {itemID, mapped, thresholdLevel} for one store")
	@PostMapping(value = "/save", headers = "Authorization", produces = "application/json")
	public String save(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, json -> service.save(json, service.userName(userResolver.userId(request))));
	}

	private String run(HttpServletRequest request, String body, Function<JsonObject, Object> action) {
		OutputResponse response = new OutputResponse();
		try {
			userResolver.userId(request); // logged-in user required
			JsonObject json = body == null || body.isBlank() ? new JsonObject()
					: JsonParser.parseString(body).getAsJsonObject();
			response.setResponse(GSON.toJson(action.apply(json)));
		} catch (MappingException e) {
			response.setError(VALIDATION, e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? UNAUTHORIZED : VALIDATION,
					e.getMessage());
		} catch (IllegalStateException | NumberFormatException e) {
			response.setError(VALIDATION, "The request body must be a JSON object with valid values");
		} catch (Exception e) {
			LOG.error("Item store mapping failed: " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}
}
