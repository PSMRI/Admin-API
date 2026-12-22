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

import java.nio.charset.StandardCharsets;
import java.util.function.BiFunction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockDocumentService;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockLocalService;
import com.iemr.admin.service.stockmovement.StockLookupService;
import com.iemr.admin.service.stockmovement.StockReceiptService;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.service.stockmovement.StockTransferService;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Stock Movement API (AMRIT Inventory BRD section 3): lookups L1-L8, Stock Entry
 * SE1-SE3, Transfer TR1-TR5, Receipt RC1-RC5, Local Purchase LP1-LP5 and Issue to
 * Camp IC1-IC3. Indents (IN1-IN6) are served by /indent/*. The user's store comes
 * from the token; send usrMappingID only when the user has several Inventory mappings.
 */
@RestController
@RequestMapping("/inventory")
public class StockMovementController {

	private static final Logger LOG = LoggerFactory.getLogger(StockMovementController.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private final StockSupport support;
	private final StockLookupService lookups;
	private final StockTransferService transfers;
	private final StockReceiptService receipts;
	private final StockLocalService local;
	private final StockDocumentService documents;
	private final com.iemr.admin.service.stockmovement.StockAdjustmentService adjustments;
	private final com.iemr.admin.service.stockmovement.InventoryAlertService alerts;
	private final com.iemr.admin.service.stockmovement.StockOpeningBalanceService openingBalances;
	private final com.iemr.admin.service.stockmovement.StockDiscrepancyService discrepancies;

	public StockMovementController(StockSupport support, StockLookupService lookups, StockTransferService transfers,
			StockReceiptService receipts, StockLocalService local, StockDocumentService documents,
			com.iemr.admin.service.stockmovement.StockAdjustmentService adjustments,
			com.iemr.admin.service.stockmovement.StockOpeningBalanceService openingBalances,
			com.iemr.admin.service.stockmovement.StockDiscrepancyService discrepancies,
			com.iemr.admin.service.stockmovement.InventoryAlertService alerts) {
		this.adjustments = adjustments;
		this.openingBalances = openingBalances;
		this.discrepancies = discrepancies;
		this.alerts = alerts;
		this.support = support;
		this.lookups = lookups;
		this.transfers = transfers;
		this.receipts = receipts;
		this.local = local;
		this.documents = documents;
	}

	/* ------------------------------ Lookups ------------------------------ */

	@Operation(summary = "L1 User store context: level, store, parent store, location, price visibility")
	@PostMapping(value = "/getUserStoreContext", headers = "Authorization", produces = "application/json")
	public String getUserStoreContext(@RequestBody(required = false) String body, HttpServletRequest request) {
		return runForServiceLine(request, body, true, (ctx, b) -> lookups.getUserStoreContext(ctx));
	}

	@Operation(summary = "L2 Active manufacturers")
	@PostMapping(value = "/getManufacturers", headers = "Authorization", produces = "application/json")
	public String getManufacturers(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, lookups::getManufacturers);
	}

	@Operation(summary = "L3 Active suppliers, with local suppliers of the user's state when includeLocal")
	@PostMapping(value = "/getSuppliers", headers = "Authorization", produces = "application/json")
	public String getSuppliers(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, lookups::getSuppliers);
	}

	@Operation(summary = "L4 Add a local supplier (visible only within the user's state)")
	@PostMapping(value = "/saveLocalSupplier", headers = "Authorization", produces = "application/json")
	public String saveLocalSupplier(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, lookups::saveLocalSupplier);
	}

	@Operation(summary = "L5 Items of a class (Consumables / Medicines); onlyInStock = stock at the user's store")
	@PostMapping(value = "/getItemsByClass", headers = "Authorization", produces = "application/json")
	public String getItemsByClass(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, lookups::getItemsByClass);
	}

	@Operation(summary = "L6 Batches of an item at the user's store, FEFO / FIFO, with nearExpiry")
	@PostMapping(value = "/getItemBatches", headers = "Authorization", produces = "application/json")
	public String getItemBatches(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, lookups::getItemBatches);
	}

	@Operation(summary = "L7 Transfer destinations (State / District / Block/TU) that have an active store")
	@PostMapping(value = "/getTransferDestinations", headers = "Authorization", produces = "application/json")
	public String getTransferDestinations(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, lookups::getTransferDestinations);
	}

	@Operation(summary = "ST1 Stock of the stores below the user's store (available, in transit, near expiry, threshold)")
	@PostMapping(value = "/stock/summary", headers = "Authorization", produces = "application/json")
	public String getStockSummary(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, lookups::getStockSummary);
	}

	@Operation(summary = "L8 Camps under the user's Block / TU")
	@PostMapping(value = "/getCamps", headers = "Authorization", produces = "application/json")
	public String getCamps(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, (ctx, b) -> lookups.getCamps(ctx));
	}

	/* ---------------------- 3.2 Stock Entry (National) ---------------------- */

	@Operation(summary = "SE1 Save stock entry against invoice (National Store Manager)")
	@PostMapping(value = "/stockEntry/save", headers = "Authorization", produces = "application/json")
	public String saveStockEntry(@RequestBody(required = false) String body, HttpServletRequest request) {
		return runForServiceLine(request, body, false, transfers::saveStockEntry);
	}

	@Operation(summary = "SE2 Stock entries: fromDate, toDate, pageNo, pageSize")
	@PostMapping(value = "/stockEntry/list", headers = "Authorization", produces = "application/json")
	public String listStockEntries(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, transfers::listStockEntries);
	}

	@Operation(summary = "SE3 One stock entry with its lines")
	@PostMapping(value = "/stockEntry/getByID", headers = "Authorization", produces = "application/json")
	public String getStockEntry(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, transfers::getStockEntry);
	}

	/* ------------------------- 3.4 Stock Transfer ------------------------- */

	@Operation(summary = "TR1 Read-only header for a new transfer (number preview, date, from store)")
	@PostMapping(value = "/transfer/getNewTransferInfo", headers = "Authorization", produces = "application/json")
	public String getNewTransferInfo(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, (ctx, b) -> transfers.getNewTransferInfo(ctx));
	}

	@Operation(summary = "TR2 Save a transfer: stock leaves the sender, status In Transit")
	@PostMapping(value = "/transfer/save", headers = "Authorization", produces = "application/json")
	public String saveTransfer(@RequestBody(required = false) String body, HttpServletRequest request) {
		return runForServiceLine(request, body, false, transfers::saveTransfer);
	}

	@Operation(summary = "TR3 Transfers Sent / Incoming with status and ageing")
	@PostMapping(value = "/transfer/list", headers = "Authorization", produces = "application/json")
	public String listTransfers(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, transfers::listTransfers);
	}

	@Operation(summary = "RC6 Receipts of a transfer: who received it, when, received / damaged / short per line")
	@PostMapping(value = "/receipt/getByTransfer", headers = "Authorization", produces = "application/json")
	public String getReceiptsByTransfer(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, transfers::getReceiptsByTransfer);
	}

	@Operation(summary = "TR4 Transfer Receipt print data (unit price for National only)")
	@PostMapping(value = "/transfer/getReceipt", headers = "Authorization", produces = "application/json")
	public String getTransferReceipt(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, transfers::getTransferReceipt);
	}

	@Operation(summary = "TR5 Cancel an In Transit transfer with nothing received; reverses the stock")
	@PostMapping(value = "/transfer/cancel", headers = "Authorization", produces = "application/json")
	public String cancelTransfer(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, transfers::cancelTransfer);
	}

	/* ---------------- 3.5 Physical Stock Entry against Receipt ---------------- */

	@Operation(summary = "RC1 In Transit / Partially Received transfers addressed to my store")
	@PostMapping(value = "/receipt/getPendingTransfers", headers = "Authorization", produces = "application/json")
	public String getPendingTransfers(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, (ctx, b) -> receipts.getPendingTransfers(ctx));
	}

	@Operation(summary = "RC2 Lines of a transfer with pendingQty")
	@PostMapping(value = "/receipt/getTransferLines", headers = "Authorization", produces = "application/json")
	public String getTransferLines(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, receipts::getTransferLines);
	}

	@Operation(summary = "RC3 Save a receipt: actual qty into stock, short / damaged as discrepancy")
	@PostMapping(value = "/receipt/save", headers = "Authorization", produces = "application/json")
	public String saveReceipt(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, receipts::saveReceipt);
	}

	@Operation(summary = "RC4 Receipt Excel template prefilled with the transfer's pending lines")
	@PostMapping(value = "/receipt/downloadTemplate", headers = "Authorization")
	public ResponseEntity<byte[]> downloadTemplate(@RequestBody(required = false) String body,
			HttpServletRequest request) {
		try {
			JsonObject json = parse(body);
			StockContext ctx = support.requireStore(request, usrMappingId(json));
			byte[] file = receipts.downloadTemplate(ctx, json);
			return file(file, "Receipt_Template_" + StockSupport.str(json, "transferID") + ".xlsx",
					"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
		} catch (RuntimeException e) {
			return jsonError(e);
		}
	}

	@Operation(summary = "RC5 Upload receipt Excel / PDF (State level, max 10 MB); nothing is saved to stock yet")
	@PostMapping(value = "/receipt/uploadDocument", headers = "Authorization", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
			produces = "application/json")
	public String uploadReceiptDocument(@RequestParam(value = "transferID", required = false) Integer transferId,
			@RequestParam(value = "usrMappingID", required = false) Integer usrMappingId,
			@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest request) {
		return respond(() -> receipts.uploadDocument(support.requireStore(request, usrMappingId), transferId, file));
	}

	/* --------------------- National stock made inactive --------------------- */

	@org.springframework.beans.factory.annotation.Autowired
	private com.iemr.admin.service.stockmovement.StockInactiveService inactiveStock;

	@Operation(summary = "SI1 National: make a batch inactive that was never transferred {itemID, batchNo, reason}")
	@PostMapping(value = "/stockInactive/inactivate", headers = "Authorization", produces = "application/json")
	public String inactivateStock(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, inactiveStock::inactivate);
	}

	@Operation(summary = "SI2 National: make inactive stock active again {inactiveID, reason?}")
	@PostMapping(value = "/stockInactive/activate", headers = "Authorization", produces = "application/json")
	public String activateStock(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, inactiveStock::activate);
	}

	@Operation(summary = "SI3 National: inactive stock of the store {status?: Inactive | Active | All}")
	@PostMapping(value = "/stockInactive/list", headers = "Authorization", produces = "application/json")
	public String listInactiveStock(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, inactiveStock::list);
	}

	/* ------------------------- 3.6 Local Purchase ------------------------- */

	@Operation(summary = "LP1 Upload the local purchase invoice copy (PDF / image, max 5 MB)")
	@PostMapping(value = "/localPurchase/uploadInvoice", headers = "Authorization",
			consumes = MediaType.MULTIPART_FORM_DATA_VALUE, produces = "application/json")
	public String uploadInvoice(@RequestParam(value = "usrMappingID", required = false) Integer usrMappingId,
			@RequestParam(value = "file", required = false) MultipartFile file, HttpServletRequest request) {
		return respond(() -> local.uploadInvoice(support.requireStore(request, usrMappingId), file));
	}

	@Operation(summary = "LP2 Save a local purchase (Pending until the level above approves)")
	@PostMapping(value = "/localPurchase/save", headers = "Authorization", produces = "application/json")
	public String saveLocalPurchase(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, local::saveLocalPurchase);
	}

	@Operation(summary = "LP3 Local purchases: direction Mine / ForApproval")
	@PostMapping(value = "/localPurchase/list", headers = "Authorization", produces = "application/json")
	public String listLocalPurchases(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, local::listLocalPurchases);
	}

	@Operation(summary = "LP4 One local purchase with lines, invoice file and approval history")
	@PostMapping(value = "/localPurchase/getByID", headers = "Authorization", produces = "application/json")
	public String getLocalPurchase(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, local::getLocalPurchase);
	}

	@Operation(summary = "LP5 Approve / Reject a local purchase (store directly above); stock IN on Approve")
	@PostMapping(value = "/localPurchase/approve", headers = "Authorization", produces = "application/json")
	public String approveLocalPurchase(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, local::approveLocalPurchase);
	}

	@Operation(summary = "Download an uploaded document (invoice copy, receipt upload)")
	@PostMapping(value = "/document/download", headers = "Authorization")
	public ResponseEntity<byte[]> downloadDocument(@RequestBody(required = false) String body,
			HttpServletRequest request) {
		try {
			JsonObject json = parse(body);
			StockContext ctx = support.context(request, usrMappingId(json), true);
			StockDocumentService.StoredDocument d = documents.loadForDownload(ctx,
					StockSupport.requireInt(json, "documentID"));
			return file(d.content, d.fileName, d.contentType == null ? "application/octet-stream" : d.contentType);
		} catch (RuntimeException e) {
			return jsonError(e);
		}
	}

	/* -------------------------- 3.7 Issue to Camp -------------------------- */

	/* ------------------------- STOP-681 opening balance ------------------------- */

	@Operation(summary = "S5.2 Opening balance: items, batches and quantities a store already holds (into stock at once, no approval)")
	@PostMapping(value = "/openingBalance/save", headers = "Authorization", produces = "application/json")
	public String saveOpeningBalance(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, openingBalances::save);
	}

	@Operation(summary = "S5.2 Correct an opening balance line: quantity / expiry / cost with a reason (stock moves by the difference, audited)")
	@PostMapping(value = "/openingBalance/update", headers = "Authorization", produces = "application/json")
	public String updateOpeningBalance(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, openingBalances::update);
	}

	@Operation(summary = "S5.2 Correct (serial, warranty) or remove an asset unit entered as opening balance, with a reason (audited)")
	@PostMapping(value = "/openingBalance/updateAsset", headers = "Authorization", produces = "application/json")
	public String updateOpeningBalanceAsset(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, openingBalances::updateAsset);
	}

	@Operation(summary = "S5.2 Opening balance lines of a store (own location and below)")
	@PostMapping(value = "/openingBalance/list", headers = "Authorization", produces = "application/json")
	public String listOpeningBalance(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, openingBalances::list);
	}

	/* ------------------------- STOP-689 discrepancy closure ------------------------- */

	@Operation(summary = "S7.4 Discrepancies of my store: direction Sent (I close them) / Incoming (I raised them), status, transferID")
	@PostMapping(value = "/discrepancy/list", headers = "Authorization", produces = "application/json")
	public String listDiscrepancies(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, discrepancies::list);
	}

	@Operation(summary = "S7.4 Close a discrepancy (sending store): Write-off, Re-dispatch (new transfer) or Return (transfer back), quantity, reason, remarks, date")
	@PostMapping(value = "/discrepancy/close", headers = "Authorization", produces = "application/json")
	public String closeDiscrepancy(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, discrepancies::close);
	}

	/* ------------------------- STOP-690 alerts ------------------------- */

	@Operation(summary = "S7.5 Alerts of my store (transfer not received in 7 days, discrepancy not closed in 7 days): {unreadOnly}")
	@PostMapping(value = "/alert/list", headers = "Authorization", produces = "application/json")
	public String listAlerts(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, alerts::list);
	}

	@Operation(summary = "S7.5 Unread alert count of my store")
	@PostMapping(value = "/alert/count", headers = "Authorization", produces = "application/json")
	public String countAlerts(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, alerts::count);
	}

	@Operation(summary = "S7.5 Mark alerts read for me: {alertIDs:[..]} or {all:true}")
	@PostMapping(value = "/alert/read", headers = "Authorization", produces = "application/json")
	public String readAlerts(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, alerts::markRead);
	}

	/* ------------------------- S9.4 adjustment / reversal ------------------------- */

	@Operation(summary = "S9.4 Stock adjustment: damage / expiry / loss taken out of the store (ledger ADJUSTMENT)")
	@PostMapping(value = "/adjustment/save", headers = "Authorization", produces = "application/json")
	public String saveAdjustment(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, adjustments::saveAdjustment);
	}

	@Operation(summary = "S9.4 Stock adjustments of a store (own location and below)")
	@PostMapping(value = "/adjustment/list", headers = "Authorization", produces = "application/json")
	public String listAdjustments(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, true, adjustments::listAdjustments);
	}

	@Operation(summary = "S9.4 Reverse an adjustment ledger entry (a correction is a reversal, never an edit)")
	@PostMapping(value = "/ledger/reverse", headers = "Authorization", produces = "application/json")
	public String reverseLedger(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, adjustments::reverse);
	}

	@Operation(summary = "IC1 Issue to camp: OUT for issued, IN for returned")
	@PostMapping(value = "/campIssue/save", headers = "Authorization", produces = "application/json")
	public String saveCampIssue(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, local::saveCampIssue);
	}

	@Operation(summary = "IC2 Record items returned from the camp after the issue")
	@PostMapping(value = "/campIssue/updateReturn", headers = "Authorization", produces = "application/json")
	public String updateCampReturn(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, local::updateCampReturn);
	}

	@Operation(summary = "IC3 Camp issues with issued, returned and consumed quantities")
	@PostMapping(value = "/campIssue/list", headers = "Authorization", produces = "application/json")
	public String listCampIssues(@RequestBody(required = false) String body, HttpServletRequest request) {
		return run(request, body, false, local::listCampIssues);
	}

	/* ------------------------------ helpers ------------------------------ */

	private String run(HttpServletRequest request, String body, boolean viewerAllowed,
			BiFunction<StockContext, JsonObject, Object> action) {
		return respond(() -> {
			JsonObject json = parse(body);
			StockContext ctx = viewerAllowed ? support.context(request, usrMappingId(json), true)
					: support.requireStore(request, usrMappingId(json));
			return action.apply(ctx, json);
		});
	}

	/**
	 * M1: like run, but providerServiceMapID (Serviceline -> State) also chooses the store when no
	 * usrMappingID is sent, and is checked against the mapping when both are sent (L1, SE1, TR2).
	 */
	private String runForServiceLine(HttpServletRequest request, String body, boolean viewerAllowed,
			BiFunction<StockContext, JsonObject, Object> action) {
		return respond(() -> {
			JsonObject json = parse(body);
			Integer psm = StockSupport.integer(json, "providerServiceMapID");
			StockContext ctx = viewerAllowed ? support.context(request, usrMappingId(json), psm, true)
					: support.requireStore(request, usrMappingId(json), psm);
			return action.apply(ctx, json);
		});
	}

	private String respond(java.util.function.Supplier<Object> action) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(GSON.toJson(action.get()));
		} catch (StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: e.getStatusCode() == IndentException.FORBIDDEN ? StockException.FORBIDDEN : StockException.VALIDATION,
					e.getMessage());
		} catch (IllegalArgumentException e) {
			response.setError(StockException.VALIDATION, e.getMessage());
		} catch (Exception e) {
			LOG.error("Stock movement API failed: " + e.getMessage(), e);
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

	private static Integer usrMappingId(JsonObject json) {
		Integer id = StockSupport.integer(json, "usrMappingID");
		return id != null ? id : StockSupport.integer(json, "usrMappingId");
	}

	private static ResponseEntity<byte[]> file(byte[] content, String fileName, String contentType) {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.parseMediaType(contentType));
		headers.setContentDisposition(
				ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build());
		return ResponseEntity.ok().headers(headers).body(content);
	}

	private ResponseEntity<byte[]> jsonError(RuntimeException e) {
		String json = respond(() -> {
			throw e;
		});
		return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json.getBytes(StandardCharsets.UTF_8));
	}
}
