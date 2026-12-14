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
package com.iemr.admin.controller.inventoryaudit;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.inventoryaudit.InventoryAuditService;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/** S9.3: read-only audit log for Super Admin, Inventory Super Admin (Sub) and State Admin (Sub). */
@RestController
@RequestMapping("/inventoryAudit")
public class InventoryAuditController {

	private static final Logger LOG = LoggerFactory.getLogger(InventoryAuditController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private final InventoryAuditService audit;
	private final StockSupport support;

	public InventoryAuditController(InventoryAuditService audit, StockSupport support) {
		this.audit = audit;
		this.support = support;
	}

	@Operation(summary = "Audit log, newest first. Filters: entityType, action, userName, entityID, stateID, "
			+ "districtID, facilityID, fromDate, toDate (yyyy-MM-dd), pageNo, pageSize")
	@GetMapping(value = "/list", headers = "Authorization", produces = "application/json")
	public String list(@RequestParam(required = false) Integer usrMappingId, @RequestParam Map<String, String> filters,
			HttpServletRequest request) {
		OutputResponse response = new OutputResponse();
		try {
			StockContext ctx = support.context(request, usrMappingId, true);
			response.setResponse(GSON.toJson(audit.list(ctx, filters)));
		} catch (StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: StockException.FORBIDDEN, e.getMessage());
		} catch (Exception e) {
			LOG.error("Audit list failed: " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}

	@Operation(summary = "File kept with a bulk upload audit entry")
	@GetMapping(value = "/file/{auditId}", headers = "Authorization")
	public ResponseEntity<?> file(@PathVariable("auditId") Integer auditId,
			@RequestParam(required = false) Integer usrMappingId, HttpServletRequest request) {
		try {
			StockContext ctx = support.context(request, usrMappingId, true);
			Object[] f = audit.file(ctx, auditId);
			HttpHeaders h = new HttpHeaders();
			h.setContentDisposition(ContentDisposition.attachment()
					.filename(f[0] == null ? "audit-" + auditId + ".json" : f[0].toString()).build());
			return ResponseEntity.ok().headers(h).contentType(MediaType.APPLICATION_OCTET_STREAM).body((byte[]) f[1]);
		} catch (StockException e) {
			OutputResponse r = new OutputResponse();
			r.setError(e.getStatusCode(), e.getMessage());
			return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(r.toString());
		} catch (Exception e) {
			LOG.error("Audit file failed: " + e.getMessage(), e);
			OutputResponse r = new OutputResponse();
			r.setError(e);
			return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(r.toString());
		}
	}
}
