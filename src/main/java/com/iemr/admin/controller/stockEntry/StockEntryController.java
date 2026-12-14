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
package com.iemr.admin.controller.stockEntry;

import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.data.stockExit.ItemStockExit;
import com.iemr.admin.data.stockentry.ItemStockEntry;
import com.iemr.admin.data.stockentry.PhysicalStockEntry;
import com.iemr.admin.data.stockentry.StockInvoice;
import com.iemr.admin.data.employeemaster.V_Userservicerolemapping;
import com.iemr.admin.data.store.M_Facility;
import com.iemr.admin.model.stockentry.StockInvoiceRequest;
import com.iemr.admin.service.stockEntry.StockEntryService;
import com.iemr.admin.repo.assetmanagement.AssetUserMappingRepo;
import com.iemr.admin.repository.store.MainStoreRepo;
import com.iemr.admin.utils.Constants;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;


@RestController
public class StockEntryController {
	private Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Autowired
	StockEntryService stockEntryService;

	@Autowired
	com.iemr.admin.service.stockmovement.StockReportService stockReportService;

	@Autowired
	com.iemr.admin.service.stockmovement.StockSupport stockSupport;

	@Autowired
	AssetUserMappingRepo assetUserMappingRepo;

	@Autowired
	MainStoreRepo mainStoreRepo;

	@Autowired
	JwtUtil jwtUtil;

	@Operation(summary = "Save National stock entry against invoice")
	@PostMapping(value = "/stockEntry/saveInvoice", headers = "Authorization")
	public String saveStockInvoice(@RequestBody StockInvoiceRequest request, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			UserStoreContext context = resolveInventoryUser(servletRequest, request == null
					? null : request.getUsrMappingId());
			if (!"national store manager".equals(normalizeRole(context.roleName))) {
				response.setError(403, "Only the National Store Manager can enter stock against invoice");
				return response.toString();
			}
			StockInvoice saved = stockEntryService.saveStockInvoice(request, context.userId,
					context.facilityId, context.providerServiceMapId);
			// S9.4: every stock movement is written to the stock ledger
			stockReportService.postStockInvoice(saved.getStockInvoiceId(), context.facilityId,
					stockSupport.userName(context.userId));
			response.setResponse(saved.toString());
		} catch (IllegalArgumentException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to save stock invoice", e);
			response.setError(e);
		}
		return response.toString();
	}

	@Operation(summary = "Get National stock invoices")
	@GetMapping(value = "/stockEntry/getAllInvoices", headers = "Authorization",
			produces = "application/json")
	public String getStockInvoices(@RequestParam(required = false) Integer usrMappingId,
			HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			UserStoreContext context = resolveInventoryUser(servletRequest, usrMappingId);
			List<StockInvoice> invoices = stockEntryService.getStockInvoices(context.facilityId);
			response.setResponse(invoices.toString());
		} catch (IllegalArgumentException e) {
			response.setError(400, e.getMessage());
	} catch (Exception e) {
			logger.error("Unable to get stock invoices", e);
			response.setError(e);
		}
		return response.toString();
	}

	private UserStoreContext resolveInventoryUser(HttpServletRequest request, Integer requestedMappingId) {
		String jwtToken = request.getHeader(Constants.JWT_TOKEN);
		if (jwtToken == null && request.getCookies() != null) {
			for (Cookie cookie : request.getCookies()) {
				if (Constants.JWT_TOKEN.equalsIgnoreCase(cookie.getName())) {
					jwtToken = cookie.getValue();
					break;
				}
			}
		}
		Claims claims = jwtToken == null ? null : jwtUtil.validateToken(jwtToken);
		Object userIdClaim = claims == null ? null : claims.get("userId");
		if (userIdClaim == null) {
			throw new IllegalArgumentException("Authenticated user could not be identified");
		}

		Integer userId;
		try {
			userId = Integer.valueOf(userIdClaim.toString());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Authenticated user ID is invalid");
		}

		List<V_Userservicerolemapping> mappings =
				assetUserMappingRepo.findActiveInventoryMappings(userId);
		if (requestedMappingId != null) {
			mappings = mappings.stream()
					.filter(mapping -> requestedMappingId.equals(mapping.getuSRMappingID()))
					.toList();
		} else if (mappings.size() > 1) {
			throw new IllegalArgumentException(
					"usrMappingId is required when the user has multiple Inventory mappings");
		}
		if (mappings.isEmpty()) {
			throw new IllegalArgumentException("No active Inventory work-location mapping was found");
		}

		V_Userservicerolemapping mapping = mappings.get(0);
		if (mapping.getWorkingLocationID() == null) {
			throw new IllegalArgumentException("The selected Inventory mapping has no store location");
		}

		Integer facilityId;
		try {
			facilityId = Integer.valueOf(mapping.getWorkingLocationID());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("The selected Inventory mapping has an invalid store location");
		}
		M_Facility facility = mainStoreRepo.findByFacilityIDAndDeleted(facilityId, false);
		if (facility == null) {
			throw new IllegalArgumentException("The selected Inventory store is not active");
		}

		return new UserStoreContext(userId, facilityId, mapping.getProviderServiceMapID(),
				mapping.getRoleName());
	}

	private String normalizeRole(String roleName) {
		return roleName == null ? "" : roleName.trim().toLowerCase(Locale.ROOT);
	}

	private static class UserStoreContext {
		private final Integer userId;
		private final Integer facilityId;
		private final Integer providerServiceMapId;
		private final String roleName;

		private UserStoreContext(Integer userId, Integer facilityId, Integer providerServiceMapId,
				String roleName) {
			this.userId = userId;
			this.facilityId = facilityId;
			this.providerServiceMapId = providerServiceMapId;
			this.roleName = roleName;
		}
	}

	@Operation(summary = "Store service point details")
	@RequestMapping(value = "/physicalStockEntry", headers = "Authorization", method = { RequestMethod.POST })
	public String physicalStockEntry(@RequestBody PhysicalStockEntry physicalStockEntry) {

		OutputResponse output = new OutputResponse();

		try {
			physicalStockEntry = stockEntryService.savePhysicalStockEntry(physicalStockEntry);

			output.setResponse(physicalStockEntry.toString());
		} catch (Exception e) {

			output.setError(e);
		}
		return output.toString();
	}

	@Operation(summary = "Get item batch for store id")
	@RequestMapping(value = "/getItemBatchForStoreID", headers = "Authorization", method = {
			RequestMethod.POST }, produces = { "application/json" })
	public String getItemBatchForStoreID(@RequestBody ItemStockEntry itemStockEntry) {

		OutputResponse response = new OutputResponse();

		try {

			List<ItemStockEntry> getData = stockEntryService.getItemBatchForStoreID(itemStockEntry);

			response.setResponse(getData.toString());

		} catch (Exception e) {

			logger.error("Unexpected error:", e);
			response.setError(e);

		}

		return response.toString();
	}

	@Operation(summary = "Allocate stock from item id")
	@RequestMapping(value = "/allocateStockFromItemID/{facilityID}", headers = "Authorization", method = {
			RequestMethod.POST }, produces = { "application/json" })
	public String allocateStockFromItemID(@PathVariable("facilityID") Integer facilityID,
			@RequestBody List<ItemStockExit> itemStockExitList) {

		OutputResponse response = new OutputResponse();

		try {

			List<ItemStockEntry> getData = stockEntryService.getItemStockFromItemID(facilityID, itemStockExitList);

			response.setResponse(getData.toString());

		} catch (Exception e) {

			logger.error("Unexpected error:", e);
			response.setError(e);

		}

		return response.toString();
	}

}
