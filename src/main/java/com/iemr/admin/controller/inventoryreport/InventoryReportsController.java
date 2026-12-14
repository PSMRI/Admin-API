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

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import com.iemr.admin.service.inventoryreport.InventoryReportsService;
import com.iemr.admin.service.inventoryreport.ReportTable;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * E10 Reports (STOP-698 .. STOP-706): GET /inventoryReports/{report} returns columns + a page of
 * rows; GET /inventoryReports/{report}/export?format=xlsx|pdf returns the whole report as a file.
 * Indent Register stays at GET /indent/register and /indent/register/export.
 */
@RestController
@RequestMapping("/inventoryReports")
public class InventoryReportsController {

	private static final Logger LOG = LoggerFactory.getLogger(InventoryReportsController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private final StockSupport support;
	private final InventoryReportsService reports;

	public InventoryReportsController(StockSupport support, InventoryReportsService reports) {
		this.support = support;
		this.reports = reports;
	}

	@Operation(summary = "Names of the reports")
	@GetMapping(value = "/list", headers = "Authorization", produces = "application/json")
	public String list() {
		OutputResponse response = new OutputResponse();
		response.setResponse(GSON.toJson(InventoryReportsService.REPORTS));
		return response.toString();
	}

	@Operation(summary = "One report: columns, filters and a page of rows (pageNo, pageSize max 1000)")
	@GetMapping(value = "/{report}", headers = "Authorization", produces = "application/json")
	public String report(@PathVariable("report") String report, @RequestParam(required = false) Integer usrMappingId,
			@RequestParam Map<String, String> filters, HttpServletRequest request) {
		OutputResponse response = new OutputResponse();
		try {
			StockContext ctx = support.context(request, usrMappingId, true);
			Map<String, String> f = new HashMap<>(filters);
			ReportTable t = reports.build(report, ctx, f);
			int pageNo = Math.max(1, parse(f.get("pageNo"), 1));
			int pageSize = Math.min(1000, Math.max(1, parse(f.get("pageSize"), 100)));
			response.setResponse(GSON.toJson(t.page(pageNo, pageSize)));
		} catch (StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: StockException.FORBIDDEN, e.getMessage());
		} catch (Exception e) {
			LOG.error("Report " + report + " failed: " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}

	@Operation(summary = "Whole report as Excel (format=xlsx, default) or PDF (format=pdf)")
	@GetMapping(value = "/{report}/export", headers = "Authorization")
	public ResponseEntity<?> export(@PathVariable("report") String report,
			@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false, defaultValue = "xlsx") String format,
			@RequestParam Map<String, String> filters, HttpServletRequest request) {
		try {
			String fmt = format.trim().toLowerCase();
			if (!fmt.equals("xlsx") && !fmt.equals("excel") && !fmt.equals("pdf")) {
				throw StockException.invalid("format must be xlsx or pdf");
			}
			StockContext ctx = support.context(request, usrMappingId, true);
			ReportTable t = reports.build(report, ctx, new HashMap<>(filters));
			boolean pdf = fmt.equals("pdf");
			String name = t.title.replaceAll("[^A-Za-z0-9]+", "_") + "_" + LocalDate.now() + (pdf ? ".pdf" : ".xlsx");
			return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
					.header(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.CONTENT_DISPOSITION)
					.contentType(pdf ? MediaType.APPLICATION_PDF
							: MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
					.body(pdf ? t.pdf() : t.xlsx());
		} catch (StockException e) {
			OutputResponse r = new OutputResponse();
			r.setError(e.getStatusCode(), e.getMessage());
			return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(r.toString());
		} catch (Exception e) {
			LOG.error("Export of " + report + " failed: " + e.getMessage(), e);
			OutputResponse r = new OutputResponse();
			r.setError(e);
			return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(r.toString());
		}
	}

	private static int parse(String v, int def) {
		try {
			return v == null || v.isBlank() ? def : Integer.parseInt(v.trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}
}
