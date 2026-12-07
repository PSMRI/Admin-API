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
package com.iemr.admin.controller.indentRequest;

import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.model.indent.IndentActionRequest;
import com.iemr.admin.model.indent.IndentCancelRequest;
import com.iemr.admin.model.indent.IndentListFilter;
import com.iemr.admin.model.indent.IndentSaveRequest;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.indent.IndentRegisterService;
import com.iemr.admin.service.indent.IndentService;
import com.iemr.admin.service.indent.IndentUserResolver;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Indent APIs (numbers follow "AMRIT Inventory – Indent API Spec (UI requirements)").
 *
 * Stores and roles come from the logged-in user's Inventory mapping, never from
 * the request. Errors use the standard wrapper with status "Failure" and, for
 * validation failures, a fieldErrors list.
 */
@RestController
@RequestMapping("/indent")
public class IndentRequestController {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Autowired
	private IndentService indentService;

	@Autowired
	private IndentRegisterService registerService;

	@Autowired
	private IndentUserResolver userResolver;

	/* ------------------------------------------------------------------ */
	/* Raise Indent screen */
	/* ------------------------------------------------------------------ */

	@Operation(summary = "0. Store switcher: the user's Inventory mappings (usrMappingId, store, role, flags). "
			+ "No usrMappingId needed")
	@GetMapping(value = "/myStores", headers = "Authorization", produces = "application/json")
	public String myStores(HttpServletRequest request) {
		return run("list my inventory stores", () -> indentService.getMyStores(userId(request)));
	}

	@Operation(summary = "1. Auto fields and role flags for the Raise Indent screen")
	@GetMapping(value = "/formDefaults", headers = "Authorization", produces = "application/json")
	public String formDefaults(@RequestParam(required = false) Integer usrMappingId, HttpServletRequest request) {
		return run("load indent defaults", () -> indentService.getFormDefaults(userId(request), usrMappingId));
	}

	@Operation(summary = "2. Category dropdown (Inventory service line), optional itemClass = Consumables / Medicines")
	@GetMapping(value = "/itemCategories", headers = "Authorization", produces = "application/json")
	public String itemCategories(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer serviceID, @RequestParam(required = false) Integer fromFacilityId,
			@RequestParam(required = false) String itemClass, HttpServletRequest request) {
		return run("list item categories", () -> indentService.getItemCategories(userId(request), usrMappingId,
				serviceID, fromFacilityId, itemClass));
	}

	@Operation(summary = "3. Type of asset dropdown (Asset Category Master, active only)")
	@GetMapping(value = "/assetTypes", headers = "Authorization", produces = "application/json")
	public String assetTypes(HttpServletRequest request) {
		return run("list asset types", () -> indentService.getAssetTypes(userId(request)));
	}

	@Operation(summary = "4. Item dropdown with current stock and threshold of the requesting store")
	@GetMapping(value = "/items", headers = "Authorization", produces = "application/json")
	public String items(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer serviceID, @RequestParam(required = false) Integer fromFacilityId,
			@RequestParam(required = false) String itemClass, @RequestParam(required = false) Integer itemCategoryId,
			@RequestParam(required = false) String search, HttpServletRequest request) {
		return run("search indent items", () -> indentService.searchItems(userId(request), usrMappingId, serviceID,
				fromFacilityId, itemClass, itemCategoryId, search));
	}

	@Operation(summary = "5. Asset dropdown with models and current stock")
	@GetMapping(value = "/assets", headers = "Authorization", produces = "application/json")
	public String assets(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) String assetType, @RequestParam(required = false) String search,
			HttpServletRequest request) {
		return run("search indent assets",
				() -> indentService.searchAssets(userId(request), usrMappingId, assetType, search));
	}

	@Operation(summary = "6. Create or update a Draft; submit = true also submits")
	@PostMapping(value = "/save", headers = "Authorization", produces = "application/json")
	public String save(@RequestBody IndentSaveRequest body, HttpServletRequest request) {
		return run("save indent", () -> indentService.save(userId(request), body));
	}

	@Operation(summary = "7. Submit a Draft to the level above")
	@PostMapping(value = "/submit/{indentId}", headers = "Authorization", produces = "application/json")
	public String submit(@PathVariable("indentId") Integer indentId,
			@RequestParam(required = false) Integer usrMappingId, HttpServletRequest request) {
		return run("submit indent", () -> indentService.submit(userId(request), usrMappingId, indentId));
	}

	@Operation(summary = "8. Delete a Draft")
	@PostMapping(value = "/deleteDraft/{indentId}", headers = "Authorization", produces = "application/json")
	public String deleteDraft(@PathVariable("indentId") Integer indentId,
			@RequestParam(required = false) Integer usrMappingId, HttpServletRequest request) {
		return run("delete draft indent", () -> indentService.deleteDraft(userId(request), usrMappingId, indentId));
	}

	/* ------------------------------------------------------------------ */
	/* My Indents screen */
	/* ------------------------------------------------------------------ */

	@Operation(summary = "9. Withdraw a Submitted indent the level above has not acted on (reason mandatory)")
	@PostMapping(value = "/cancel/{indentId}", headers = "Authorization", produces = "application/json")
	public String cancel(@PathVariable("indentId") Integer indentId,
			@RequestBody(required = false) IndentCancelRequest body, HttpServletRequest request) {
		return run("cancel indent", () -> {
			IndentCancelRequest b = body == null ? new IndentCancelRequest() : body;
			b.setIndentId(indentId);
			return indentService.cancel(userId(request), b);
		});
	}

	@Operation(summary = "10. Indents raised by my store: status, indentType, fromDate, toDate, search, pageNo, pageSize")
	@GetMapping(value = "/raised", headers = "Authorization", produces = "application/json")
	public String raised(IndentListFilter filter, HttpServletRequest request) {
		return run("list raised indents", () -> indentService.getRaised(userId(request), filter));
	}

	/* ------------------------------------------------------------------ */
	/* Approve Indent screen */
	/* ------------------------------------------------------------------ */

	@Operation(summary = "13. Indents raised to my store: status, fromFacilityId, indentType, onlyDuplicates, "
			+ "onlyAlerts, pageNo, pageSize. Alerts first, then oldest submitted")
	@GetMapping(value = "/forApproval", headers = "Authorization", produces = "application/json")
	public String forApproval(IndentListFilter filter, HttpServletRequest request) {
		return run("list indents for approval", () -> indentService.getForApproval(userId(request), filter));
	}

	@Operation(summary = "14. Approve / Reject / Hold lines; returns { indent, warnings }")
	@PostMapping(value = "/action", headers = "Authorization", produces = "application/json")
	public String action(@RequestBody IndentActionRequest body, HttpServletRequest request) {
		return run("action indent", () -> indentService.takeAction(userId(request), body));
	}

	@Operation(summary = "15. Indents pending with my store beyond the configured number of days")
	@GetMapping(value = "/pendingAlerts", headers = "Authorization", produces = "application/json")
	public String pendingAlerts(@RequestParam(required = false) Integer usrMappingId, HttpServletRequest request) {
		return run("list pending indent alerts", () -> indentService.getPendingAlerts(userId(request), usrMappingId));
	}

	@Operation(summary = "16. Menu badge counts")
	@GetMapping(value = "/alertCount", headers = "Authorization", produces = "application/json")
	public String alertCount(@RequestParam(required = false) Integer usrMappingId, HttpServletRequest request) {
		return run("count indent alerts", () -> indentService.getAlertCount(userId(request), usrMappingId));
	}

	/* ------------------------------------------------------------------ */
	/* Stock Transfer link */
	/* ------------------------------------------------------------------ */

	@Operation(summary = "17. Against Indent No. dropdown: toFacilityId = store receiving the transfer (optional)")
	@GetMapping(value = "/forTransfer", headers = "Authorization", produces = "application/json")
	public String forTransfer(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer toFacilityId, HttpServletRequest request) {
		return run("list indents for transfer",
				() -> indentService.getForTransfer(userId(request), usrMappingId, toFacilityId));
	}

	@Operation(summary = "19. Recalculate fulfilment from transfers made against the indent")
	@PostMapping(value = "/refreshFulfilment/{indentId}", headers = "Authorization", produces = "application/json")
	public String refreshFulfilment(@PathVariable("indentId") Integer indentId, HttpServletRequest request) {
		return run("refresh indent fulfilment", () -> {
			userId(request); // authenticated callers only
			return indentService.refreshFulfilment(indentId);
		});
	}

	/* ------------------------------------------------------------------ */
	/* Indent Register report */
	/* ------------------------------------------------------------------ */

	@Operation(summary = "20. Indent Register: own store and below. fromDate and toDate mandatory (max 1 year). "
			+ "Filters: stateId, districtId, blockId, fromFacilityId, toFacilityId, indentType, status, "
			+ "minPendingDays, pageNo, pageSize, sortBy (indentDate|pendingDays|status), sortDir")
	@GetMapping(value = "/register", headers = "Authorization", produces = "application/json")
	public String register(IndentListFilter filter, HttpServletRequest request) {
		return run("load indent register", () -> registerService.getRegister(userId(request), filter));
	}

	@Operation(summary = "21. Export the Indent Register (same filters, no paging), one row per line; format = xlsx or pdf")
	@GetMapping(value = "/register/export", headers = "Authorization")
	public ResponseEntity<byte[]> exportRegister(IndentListFilter filter,
			@RequestParam(required = false, defaultValue = "xlsx") String format, HttpServletRequest request) {
		try {
			IndentRegisterService.ExportFile file = registerService.exportRegister(userId(request), filter, format);
			return ResponseEntity.ok()
					.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + file.fileName + "\"")
					.header(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.CONTENT_DISPOSITION)
					.contentType(MediaType.parseMediaType(file.contentType)).body(file.content);
		} catch (IndentException e) {
			return jsonBody(e.toResponseJson());
		} catch (Exception e) {
			logger.error("Unable to export indent register", e);
			OutputResponse out = new OutputResponse();
			out.setError(OutputResponse.GENERIC_FAILURE, "Unable to export indent register");
			return jsonBody(out.toString());
		}
	}

	/* ------------------------------------------------------------------ */
	/* One indent (keep these after the literal paths) */
	/* ------------------------------------------------------------------ */

	@Operation(summary = "11. One indent with lines (requester, approver or read-only view)")
	@GetMapping(value = "/{indentId}", headers = "Authorization", produces = "application/json")
	public String getById(@PathVariable("indentId") Integer indentId,
			@RequestParam(required = false) Integer usrMappingId, @RequestParam(required = false) Integer serviceID,
			@RequestParam(required = false) Integer fromFacilityId, HttpServletRequest request) {
		return run("get indent",
				() -> indentService.getById(userId(request), usrMappingId, serviceID, fromFacilityId, indentId));
	}

	@Operation(summary = "12. Status timeline, oldest first")
	@GetMapping(value = "/{indentId}/history", headers = "Authorization", produces = "application/json")
	public String history(@PathVariable("indentId") Integer indentId,
			@RequestParam(required = false) Integer usrMappingId, @RequestParam(required = false) Integer serviceID,
			@RequestParam(required = false) Integer fromFacilityId, HttpServletRequest request) {
		return run("get indent history",
				() -> indentService.getHistory(userId(request), usrMappingId, serviceID, fromFacilityId, indentId));
	}

	/* ------------------------------------------------------------------ */

	@FunctionalInterface
	private interface Call {
		String get();
	}

	private String run(String what, Call call) {
		try {
			OutputResponse response = new OutputResponse();
			response.setResponse(call.get());
			return response.toString();
		} catch (IndentException e) {
			return e.toResponseJson();
		} catch (Exception e) {
			logger.error("Unable to " + what, e);
			OutputResponse response = new OutputResponse();
			response.setError(e);
			return response.toString();
		}
	}

	private static ResponseEntity<byte[]> jsonBody(String json) {
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
				.body(json.getBytes(StandardCharsets.UTF_8));
	}

	private Integer userId(HttpServletRequest request) {
		return userResolver.userId(request);
	}
}
