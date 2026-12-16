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
package com.iemr.admin.service.stockmovement;

import static com.iemr.admin.service.stockmovement.StockSupport.array;
import static com.iemr.admin.service.stockmovement.StockSupport.date;
import static com.iemr.admin.service.stockmovement.StockSupport.dateStr;
import static com.iemr.admin.service.stockmovement.StockSupport.decimal;
import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.money;
import static com.iemr.admin.service.stockmovement.StockSupport.normStatus;
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.requireStr;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;
import com.iemr.admin.data.stockentry.StockInvoice;
import com.iemr.admin.model.indent.IndentTransferCheck;
import com.iemr.admin.model.stockentry.StockInvoiceRequest;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.indent.IndentService;
import com.iemr.admin.service.inventorymovement.InventoryMovementService;
import com.iemr.admin.service.stockEntry.StockEntryService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** 3.2 Stock Entry against Invoice (SE1 - SE3) and 3.4 Stock Transfer (TR1 - TR5). */
@Service
public class StockTransferService {

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;
	private final StockEntryService stockEntryService;
	private final IndentService indentService;
	private final InventoryMovementService movementService;

	public StockTransferService(StockSupport support, StockEntryService stockEntryService, IndentService indentService,
			InventoryMovementService movementService) {
		this.support = support;
		this.stockEntryService = stockEntryService;
		this.indentService = indentService;
		this.movementService = movementService;
	}

	/* ================================================================== */
	/* 3.2 Stock Entry against Invoice (National) */
	/* ================================================================== */

	/* SE1 inventory/stockEntry/save */
	@Transactional
	public Map<String, Object> saveStockEntry(StockContext ctx, JsonObject body) {
		requireNationalStoreManager(ctx);
		String itemClass = StockSupport.normalizeItemClass(requireStr(body, "itemClass"));
		Date entryDate = requireDate(body, "entryDate");
		Date invoiceDate = requireDate(body, "invoiceDate");
		StockSupport.notFuture(entryDate, "entryDate");
		StockSupport.notFuture(invoiceDate, "invoiceDate");
		BigDecimal invoiceCost = decimal(body, "invoiceCost");
		if (invoiceCost == null) {
			throw StockException.invalid("invoiceCost is mandatory");
		}

		StockInvoiceRequest req = new StockInvoiceRequest();
		req.setUsrMappingId(ctx.usrMappingId);
		req.setItemClass(itemClass);
		req.setReferenceNumber(requireStr(body, "referenceNo"));
		req.setEntryDate(entryDate);
		req.setManufacturerId(requireInt(body, "manufacturerID"));
		req.setSupplierId(requireInt(body, "supplierID"));
		req.setInvoiceNumber(requireStr(body, "invoiceNo"));
		req.setInvoiceDate(invoiceDate);
		req.setInvoiceCost(invoiceCost);
		req.setPurchaseOrderNumber(str(body, "poNo"));

		List<JsonObject> items = array(body, "items");
		if (items.isEmpty()) {
			throw StockException.invalid("At least one item line is required");
		}
		Set<Integer> itemIds = new HashSet<>();
		items.forEach(i -> itemIds.add(requireInt(i, "itemID")));
		Map<Integer, Object[]> itemInfo = support.items(itemIds);
		List<StockInvoiceRequest.StockInvoiceLineRequest> lines = new ArrayList<>();
		BigDecimal total = BigDecimal.ZERO;
		for (JsonObject i : items) {
			Integer itemId = requireInt(i, "itemID");
			support.requireItemOfClass(itemInfo, itemId, itemClass);
			Integer qty = requireInt(i, "quantity");
			BigDecimal unitCost = decimal(i, "unitCost");
			BigDecimal lineAmount = decimal(i, "lineAmount");
			if (qty <= 0) {
				throw StockException.invalid("Quantity must be greater than zero for " + itemInfo.get(itemId)[0]);
			}
			if (lineAmount != null) {
				// E3: the UI may send the line amount; per-item cost = line amount / quantity
				if (lineAmount.signum() < 0) {
					throw StockException.invalid("lineAmount must be zero or more for " + itemInfo.get(itemId)[0]);
				}
				unitCost = lineAmount.divide(BigDecimal.valueOf(qty), 4, java.math.RoundingMode.HALF_UP);
			}
			if (unitCost == null || unitCost.signum() < 0) {
				throw StockException.invalid("unitCost must be zero or more for " + itemInfo.get(itemId)[0]);
			}
			String batchNo = str(i, "batchNo");
			Date expiry = date(i, "expiryDate");
			if (StockSupport.isMedicines(itemClass) && (batchNo == null || expiry == null)) {
				throw StockException.invalid("Batch number and expiry date are mandatory for medicine "
						+ itemInfo.get(itemId)[0]);
			}
			if (expiry != null && !expiry.toLocalDate().isAfter(LocalDate.now())) {
				throw StockException.invalid("Expiry date must be a future date for " + itemInfo.get(itemId)[0]);
			}
			StockInvoiceRequest.StockInvoiceLineRequest line = new StockInvoiceRequest.StockInvoiceLineRequest();
			line.setItemId(itemId);
			line.setQuantity(qty);
			line.setPerItemCost(unitCost);
			line.setLineAmount(lineAmount);
			line.setBatchNo(batchNo);
			line.setExpiryDate(expiry);
			lines.add(line);
			// E3: each line rounded to 2 decimals, as stored
			total = total.add(money(lineAmount != null ? lineAmount : unitCost.multiply(BigDecimal.valueOf(qty))));
		}
		req.setLines(lines);

		StockInvoice saved;
		try {
			saved = stockEntryService.saveStockInvoice(req, ctx.userId, ctx.storeId, ctx.providerServiceMapId);
		} catch (IllegalArgumentException e) {
			throw StockException.invalid(e.getMessage());
		}
		Integer id = saved.getStockInvoiceId();
		String number = support.nextNumber("STE", ctx);
		em.createNativeQuery("UPDATE t_stock_invoice SET StockEntryNo = :n WHERE StockInvoiceID = :id")
				.setParameter("n", number).setParameter("id", id).executeUpdate();
		for (StockInvoiceRequest.StockInvoiceLineRequest l : lines) {
			support.ledger(ctx.storeId, l.getItemId(), l.getBatchNo(), l.getExpiryDate(), "STOCK_ENTRY",
					l.getQuantity(), 0, l.getPerItemCost(), "STOCK_ENTRY", id, number, ctx.userName);
		}
		support.audit(ctx, "STOCK_ENTRY", id, "SAVE", null, number);

		BigDecimal totalLine = money(total);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("stockEntryID", id);
		m.put("stockEntryNo", number);
		if (ctx.canViewPrice) {
			m.put("totalLineAmount", totalLine);
			m.put("invoiceCostMismatch", money(invoiceCost).compareTo(totalLine) != 0);
		}
		return m;
	}

	/* SE2 inventory/stockEntry/list */
	@Transactional(readOnly = true)
	public Map<String, Object> listStockEntries(StockContext ctx, JsonObject body) {
		requireNationalView(ctx);
		Date from = date(body, "fromDate");
		Date to = date(body, "toDate");
		StringBuilder where = new StringBuilder(" WHERE (si.Deleted IS NULL OR si.Deleted = 0)");
		if (ctx.hasStore()) {
			where.append(" AND si.FacilityID = :store");
		}
		if (from != null) {
			where.append(" AND si.EntryDate >= :from");
		}
		if (to != null) {
			where.append(" AND si.EntryDate <= :to");
		}
		int pageNo = StockSupport.pageNo(body);
		int pageSize = StockSupport.pageSize(body);
		Query count = em.createNativeQuery("SELECT COUNT(*) FROM t_stock_invoice si" + where);
		Query q = em.createNativeQuery(stockEntrySelect() + where
				+ " ORDER BY si.EntryDate DESC, si.StockInvoiceID DESC LIMIT :off, :size");
		for (Query x : List.of(count, q)) {
			if (ctx.hasStore()) {
				x.setParameter("store", ctx.storeId);
			}
			if (from != null) {
				x.setParameter("from", from);
			}
			if (to != null) {
				x.setParameter("to", to);
			}
		}
		q.setParameter("off", (pageNo - 1) * pageSize).setParameter("size", pageSize);
		List<Map<String, Object>> items = new ArrayList<>();
		for (Object r : q.getResultList()) {
			items.add(stockEntryHeader(ctx, (Object[]) r));
		}
		return page(items, ((Number) count.getSingleResult()).longValue());
	}

	/* SE3 inventory/stockEntry/getByID */
	@Transactional(readOnly = true)
	public Map<String, Object> getStockEntry(StockContext ctx, JsonObject body) {
		requireNationalView(ctx);
		Integer id = requireInt(body, "stockEntryID");
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery(stockEntrySelect()
				+ " WHERE si.StockInvoiceID = :id AND (si.Deleted IS NULL OR si.Deleted = 0)").setParameter("id", id)
				.getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Stock entry " + id + " was not found");
		}
		Object[] h = rows.get(0);
		support.requireVisible(ctx, toInt(h[13]), "This stock entry");
		Map<String, Object> m = stockEntryHeader(ctx, h);
		@SuppressWarnings("unchecked")
		List<Object[]> lines = em.createNativeQuery("SELECT l.StockInvoiceLineID, l.ItemID, i.ItemCode, i.ItemName, "
				+ "l.Quantity, l.PerItemCost, l.LineAmount, l.BatchNo, l.ExpiryDate FROM t_stock_invoice_line l "
				+ "LEFT JOIN m_item i ON i.ItemID = l.ItemID WHERE l.StockInvoiceID = :id "
				+ "AND (l.Deleted IS NULL OR l.Deleted = 0) ORDER BY l.StockInvoiceLineID").setParameter("id", id)
				.getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] l : lines) {
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("stockEntryLineID", toInt(l[0]));
			x.put("itemID", toInt(l[1]));
			x.put("itemCode", l[2]);
			x.put("itemName", l[3]);
			x.put("quantity", toIntOrZero(l[4]));
			if (ctx.canViewPrice) {
				x.put("unitCost", money(l[5]));
				x.put("lineAmount", money(l[6]));
			}
			x.put("batchNo", l[7]);
			x.put("expiryDate", dateStr(l[8]));
			out.add(x);
		}
		m.put("items", out);
		return m;
	}

	private static String stockEntrySelect() {
		return "SELECT si.StockInvoiceID, si.StockEntryNo, si.EntryDate, si.ReferenceNumber, si.ItemClass, "
				+ "si.InvoiceNumber, si.InvoiceDate, si.InvoiceCost, si.PurchaseOrderNumber, si.ManufacturerID, "
				+ "m.ManufacturerName, si.SupplierID, s.SupplierName, si.FacilityID, si.CreatedBy, "
				+ "(SELECT COUNT(*) FROM t_stock_invoice_line l WHERE l.StockInvoiceID = si.StockInvoiceID "
				+ "AND (l.Deleted IS NULL OR l.Deleted = 0)), "
				+ "(SELECT SUM(l.LineAmount) FROM t_stock_invoice_line l WHERE l.StockInvoiceID = si.StockInvoiceID "
				+ "AND (l.Deleted IS NULL OR l.Deleted = 0)) "
				+ "FROM t_stock_invoice si LEFT JOIN m_manufacturer m ON m.ManufacturerID = si.ManufacturerID "
				+ "LEFT JOIN m_supplier s ON s.SupplierID = si.SupplierID";
	}

	private Map<String, Object> stockEntryHeader(StockContext ctx, Object[] r) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("stockEntryID", toInt(r[0]));
		m.put("stockEntryNo", r[1]);
		m.put("entryDate", dateStr(r[2]));
		m.put("referenceNo", r[3]);
		m.put("itemClass", r[4]);
		m.put("invoiceNo", r[5]);
		m.put("invoiceDate", dateStr(r[6]));
		m.put("poNo", r[8]);
		m.put("manufacturerID", toInt(r[9]));
		m.put("manufacturerName", r[10]);
		m.put("supplierID", toInt(r[11]));
		m.put("supplierName", r[12]);
		m.put("storeID", toInt(r[13]));
		m.put("createdBy", r[14]);
		m.put("lineCount", toIntOrZero(r[15]));
		if (ctx.canViewPrice) {
			BigDecimal total = money(r[16]);
			m.put("invoiceCost", money(r[7]));
			m.put("totalLineAmount", total);
			m.put("invoiceCostMismatch", r[7] != null && total != null && money(r[7]).compareTo(total) != 0);
		}
		return m;
	}

	private void requireNationalStoreManager(StockContext ctx) {
		support.requireLevel(ctx, "save a stock entry against invoice", StockContext.NATIONAL);
		String role = ctx.roleName == null ? "" : ctx.roleName.toLowerCase(Locale.ROOT);
		if (!ctx.approver && !role.contains("super admin") && !role.contains("superadmin")) {
			throw StockException.forbidden("Only the National Store Manager, SuperAdmin or Inventory SuperAdmin "
					+ "can save a stock entry against invoice");
		}
	}

	private void requireNationalView(StockContext ctx) {
		if (!ctx.isLevel(StockContext.NATIONAL) && !ctx.globalViewer) {
			throw StockException.forbidden("Stock entries against invoice are kept at the National store");
		}
	}

	/* ================================================================== */
	/* 3.4 Stock Transfer (top-down) */
	/* ================================================================== */

	/* TR1 inventory/transfer/getNewTransferInfo */
	@Transactional(readOnly = true)
	public Map<String, Object> getNewTransferInfo(StockContext ctx) {
		requireSender(ctx);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("transferNo", support.previewNumber("TRF", ctx));
		m.put("transferDate", LocalDate.now().toString());
		m.put("fromStoreID", ctx.storeId);
		m.put("fromStoreName", ctx.storeName);
		return m;
	}

	/* TR2 inventory/transfer/save */
	@Transactional
	public Map<String, Object> saveTransfer(StockContext ctx, JsonObject body) {
		requireSender(ctx);
		String referenceNo = requireStr(body, "referenceNo");
		String itemClass = StockSupport.normalizeItemClass(requireStr(body, "itemClass"));
		Integer indentId = integer(body, "indentID");
		// Against an indent the receiver is the store that raised it (BRD 3.4), whatever location is
		// picked on screen: a raising store outside the sender's district list (e.g. a block store
		// mapped to another district) could otherwise never be sent its approved indent.
		Integer toStoreId = indentId != null ? indentFromStore(indentId)
				: resolveDestination(ctx, integer(body, "toStateID"), integer(body, "toDistrictID"),
						integer(body, "toBlockID"));
		if (toStoreId.equals(ctx.storeId)) {
			throw StockException.invalid("The destination cannot be your own store");
		}

		List<JsonObject> items = array(body, "items");
		if (items.isEmpty()) {
			throw StockException.invalid("At least one item line is required");
		}
		Set<Integer> itemIds = new HashSet<>();
		items.forEach(i -> itemIds.add(requireInt(i, "itemID")));
		Map<Integer, Object[]> itemInfo = support.items(itemIds);
		Map<String, Integer> totals = new LinkedHashMap<>();
		for (JsonObject i : items) {
			Integer itemId = requireInt(i, "itemID");
			support.requireItemOfClass(itemInfo, itemId, itemClass);
			String batchNo = requireStr(i, "batchNo");
			int qty = requireInt(i, "quantity");
			if (qty <= 0) {
				throw StockException.invalid("Quantity must be greater than zero for " + itemInfo.get(itemId)[0]);
			}
			totals.merge(itemId + "|" + batchNo, qty, Integer::sum);
		}

		// lock order: indent first (same as /indent and /inventoryMovement), then stock rows
		if (indentId != null) {
			IndentTransferCheck check = new IndentTransferCheck();
			check.setAgainstIndentId(indentId);
			check.setUsrMappingId(ctx.usrMappingId);
			check.setFromFacilityId(ctx.storeId);
			check.setToFacilityId(toStoreId);
			int index = 0;
			for (JsonObject i : items) {
				IndentTransferCheck.Line line = new IndentTransferCheck.Line();
				line.setLineIndex(index++);
				line.setIndentItemId(integer(i, "indentItemID"));
				line.setItemId(requireInt(i, "itemID"));
				line.setTransferredQuantity(requireInt(i, "quantity"));
				check.getLines().add(line);
			}
			try {
				indentService.lockAndValidateTransfer(ctx.userId, check);
			} catch (IndentException e) {
				throw new StockException(e.getStatusCode() == IndentException.FORBIDDEN ? StockException.FORBIDDEN
						: StockException.VALIDATION, e.getMessage());
			}
		}

		// take stock per item + batch (row locks) and keep expiry / cost for the lines
		Map<String, StockSupport.Taken> taken = new LinkedHashMap<>();
		for (Map.Entry<String, Integer> t : totals.entrySet()) {
			String[] k = t.getKey().split("\\|", 2);
			taken.put(t.getKey(), support.takeStock(ctx.storeId, Integer.valueOf(k[0]), k[1], t.getValue(), "Transfer"));
		}

		String number = support.nextNumber("TRF", ctx);
		em.createNativeQuery("INSERT INTO t_inventory_movement (MovementNumber, MovementType, MovementDate, "
				+ "ReferenceNumber, FromFacilityID, ToFacilityID, AgainstIndentID, Status, Remarks, CreatedBy, Deleted, "
				+ "ChallanNo, ItemClass) VALUES (:n, 'TRANSFER', CURDATE(), :r, :f, :t, :ind, 'In Transit', :rem, :u, 0, "
				+ ":ch, :ic)").setParameter("n", number).setParameter("r", referenceNo).setParameter("f", ctx.storeId)
				.setParameter("t", toStoreId).setParameter("ind", indentId).setParameter("rem", str(body, "remarks"))
				.setParameter("u", ctx.userName).setParameter("ch", str(body, "challanNo"))
				.setParameter("ic", itemClass).executeUpdate();
		Integer transferId = support.lastInsertId();
		for (JsonObject i : items) {
			Integer itemId = requireInt(i, "itemID");
			String batchNo = requireStr(i, "batchNo");
			int qty = requireInt(i, "quantity");
			StockSupport.Taken tk = taken.get(itemId + "|" + batchNo);
			em.createNativeQuery("INSERT INTO t_inventory_movement_line (MovementID, IndentItemID, ItemID, BatchNo, "
					+ "ExpiryDate, TransferredQuantity, UnitCost, Remarks, Deleted) "
					+ "VALUES (:m, :ii, :i, :b, :e, :q, :c, :rem, 0)").setParameter("m", transferId)
					.setParameter("ii", indentId == null ? null : integer(i, "indentItemID")).setParameter("i", itemId)
					.setParameter("b", batchNo).setParameter("e", tk.expiryDate).setParameter("q", qty)
					.setParameter("c", tk.unitCost == null ? null : tk.unitCost.setScale(2, RoundingMode.HALF_UP))
					.setParameter("rem", str(i, "remarks")).executeUpdate();
			// Smart suggestions v1.1: the rebalance suggestion this line came from, {indentId, batchID}
			// (stored as "indentId:batchID"), on the line or for the whole transfer; counted in
			// expirySavedThisMonth once received
			String suggestionRef = suggestionRef(i) != null ? suggestionRef(i) : suggestionRef(body);
			if (suggestionRef != null && !suggestionRef.isBlank() && hasSuggestionRef()) {
				em.createNativeQuery("UPDATE t_inventory_movement_line SET SuggestionRef = :r WHERE MovementLineID = "
						+ "LAST_INSERT_ID()").setParameter("r", suggestionRef.trim().length() > 100
								? suggestionRef.trim().substring(0, 100) : suggestionRef.trim()).executeUpdate();
			}
			support.ledger(ctx.storeId, itemId, batchNo, tk.expiryDate, "TRANSFER_OUT", 0, qty, tk.unitCost,
					"TRANSFER", transferId, number, ctx.userName);
		}
		String indentStatus = null;
		if (indentId != null) {
			indentStatus = indentService.refreshFulfilmentInTransaction(indentId, ctx.userName);
		}
		support.audit(ctx, "INVENTORY_MOVEMENT", transferId, "SAVE", null, "In Transit");

		Object[] dest = support.facility(toStoreId);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("transferID", transferId);
		m.put("transferNo", number);
		m.put("transferDate", LocalDate.now().toString());
		m.put("toStoreID", toStoreId);
		m.put("toStoreName", dest == null ? null : dest[1]);
		m.put("status", "In Transit");
		if (indentId != null) {
			m.put("indentID", indentId);
			m.put("indentStatus", indentStatus);
		}
		return m;
	}

	/**
	 * The deepest location sent is the destination. National: State (+ District (+ Block)).
	 * State: a District of its own state. District: a Block / TU of its own district.
	 */
	/** Store that raised the indent (t_indent_request.FromFacilityID). */
	private Integer indentFromStore(Integer indentId) {
		Object from = single("SELECT r.FromFacilityID FROM t_indent_request r WHERE r.IndentID = :id "
				+ "AND (r.Deleted IS NULL OR r.Deleted = 0)", indentId);
		if (from == null) {
			throw StockException.invalid("Indent " + indentId + " was not found");
		}
		return toInt(from);
	}

	private Integer resolveDestination(StockContext ctx, Integer stateId, Integer districtId, Integer blockId) {
		if (ctx.isLevel(StockContext.NATIONAL)) {
			if (stateId == null) {
				throw StockException.invalid("toStateID is mandatory");
			}
			if (blockId != null && districtId == null) {
				throw StockException.invalid("toDistrictID is mandatory when toBlockID is sent");
			}
		} else if (ctx.isLevel(StockContext.STATE)) {
			if (districtId == null || blockId != null) {
				throw StockException.invalid("A State store must send a District of its own state (toDistrictID only)");
			}
			stateId = ctx.stateId;
		} else if (ctx.isLevel(StockContext.DISTRICT)) {
			if (blockId == null) {
				throw StockException.invalid("A District store must send a Block / TU of its own district (toBlockID)");
			}
			stateId = ctx.stateId;
			if (districtId != null && !districtId.equals(ctx.districtId)) {
				throw StockException.forbidden("A District store can transfer only to blocks / TUs of its own district");
			}
			districtId = ctx.districtId;
		}
		if (districtId != null) {
			Object st = single("SELECT d.StateID FROM m_district d WHERE d.DistrictID = :id", districtId);
			if (st == null || !stateId.equals(toInt(st))) {
				throw StockException.invalid("District " + districtId + " is not in state " + stateId);
			}
		}
		if (blockId != null) {
			Object di = single("SELECT b.DistrictID FROM m_districtblock b WHERE b.BlockID = :id", blockId);
			if (di == null || !districtId.equals(toInt(di))) {
				throw StockException.invalid("Block / TU " + blockId + " is not in district " + districtId);
			}
		}
		// the store of the deepest location sent; level from the facility type (State / District /
		// Block Store) or, when the type does not say, from the location columns
		String level = blockId != null ? StockContext.BLOCK
				: districtId != null ? StockContext.DISTRICT : StockContext.STATE;
		// M2: only stores of the sender's service line (MMU, StopTB ...)
		Object[] service = support.serviceOf(ctx.providerServiceMapId);
		Integer serviceId = service == null ? null : toInt(service[0]);
		List<Object[]> stores = support.storesAt(level, stateId, districtId, blockId, ctx.storeId, serviceId);
		if (stores.isEmpty()) {
			String place = support.locationName(stateId, districtId, blockId);
			throw StockException.invalid(place + " has no active " + (service == null ? "" : service[1] + " ")
					+ level + " store. Create one with facility type '" + level.replace("/TU", "") + " Store'"
					+ (service == null ? "" : " and map it to the " + service[1] + " service line") + ".");
		}
		return toInt(stores.get(0)[0]);
	}

	/* TR3 inventory/transfer/list */
	@Transactional(readOnly = true)
	public Map<String, Object> listTransfers(StockContext ctx, JsonObject body) {
		String direction = requireStr(body, "direction");
		boolean sent = direction.equalsIgnoreCase("Sent");
		if (!sent && !direction.equalsIgnoreCase("Incoming")) {
			throw StockException.invalid("direction must be Sent or Incoming");
		}
		String status = str(body, "status");
		Date from = date(body, "fromDate");
		Date to = date(body, "toDate");
		StringBuilder where = new StringBuilder(" WHERE m.MovementType = 'TRANSFER' AND m.Deleted = 0 AND m."
				+ (sent ? "FromFacilityID" : "ToFacilityID") + " = :store");
		if (status != null) {
			where.append(" AND REPLACE(REPLACE(UPPER(m.Status), ' ', '_'), '-', '_') = :st");
		}
		if (from != null) {
			where.append(" AND m.MovementDate >= :from");
		}
		if (to != null) {
			where.append(" AND m.MovementDate <= :to");
		}
		int pageNo = StockSupport.pageNo(body);
		int pageSize = StockSupport.pageSize(body);
		Query count = em.createNativeQuery("SELECT COUNT(*) FROM t_inventory_movement m" + where);
		Query q = em.createNativeQuery("SELECT m.MovementID, m.MovementNumber, m.MovementDate, m.ReferenceNumber, "
				+ "m.FromFacilityID, m.ToFacilityID, m.Status, m.AgainstIndentID, m.ChallanNo, m.ItemClass, "
				+ "(SELECT COUNT(*) FROM t_inventory_movement_line l WHERE l.MovementID = m.MovementID AND l.Deleted = 0), "
				+ "(SELECT SUM(l.TransferredQuantity) FROM t_inventory_movement_line l WHERE l.MovementID = m.MovementID "
				+ "AND l.Deleted = 0), DATEDIFF(CURDATE(), m.MovementDate) FROM t_inventory_movement m" + where
				+ " ORDER BY m.MovementDate DESC, m.MovementID DESC LIMIT :off, :size");
		for (Query x : List.of(count, q)) {
			x.setParameter("store", ctx.storeId);
			if (status != null) {
				x.setParameter("st", normStatus(status));
			}
			if (from != null) {
				x.setParameter("from", from);
			}
			if (to != null) {
				x.setParameter("to", to);
			}
		}
		q.setParameter("off", (pageNo - 1) * pageSize).setParameter("size", pageSize);
		@SuppressWarnings("unchecked")
		List<Object[]> rows = q.getResultList();
		Set<Integer> storeIds = new HashSet<>();
		rows.forEach(r -> {
			storeIds.add(toInt(r[4]));
			storeIds.add(toInt(r[5]));
		});
		Map<Integer, String[]> stores = support.storeLocations(storeIds);
		List<Map<String, Object>> items = new ArrayList<>();
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("transferID", toInt(r[0]));
			m.put("transferNo", r[1]);
			m.put("transferDate", dateStr(r[2]));
			m.put("referenceNo", r[3]);
			m.put("fromStoreID", toInt(r[4]));
			m.put("fromStoreName", name(stores, toInt(r[4])));
			m.put("toStoreID", toInt(r[5]));
			m.put("toStoreName", name(stores, toInt(r[5])));
			m.put("status", r[6]);
			m.put("indentID", toInt(r[7]));
			m.put("challanNo", r[8]);
			m.put("itemClass", r[9]);
			m.put("itemCount", toIntOrZero(r[10]));
			m.put("totalQuantity", toIntOrZero(r[11]));
			String st = normStatus((String) r[6]);
			m.put("ageingDays", st.equals("IN_TRANSIT") || st.equals("PARTIALLY_RECEIVED") ? toIntOrZero(r[12]) : null);
			items.add(m);
		}
		return page(items, ((Number) count.getSingleResult()).longValue());
	}

	/*
	 * RC6 inventory/receipt/getByTransfer (R1): the receipts of a transfer, oldest first, with
	 * received / damaged / short quantity per line. Same callers as TR4; no price fields.
	 */
	@Transactional(readOnly = true)
	@SuppressWarnings("unchecked")
	public Map<String, Object> getReceiptsByTransfer(StockContext ctx, JsonObject body) {
		Integer id = requireInt(body, "transferID");
		Object[] h = transferHeader(id);
		Integer from = toInt(h[4]);
		Integer to = toInt(h[5]);
		if (!support.canSeeStore(ctx, from) && !support.canSeeStore(ctx, to)) {
			throw StockException.forbidden("This transfer belongs to stores outside your location");
		}
		List<Object[]> receipts = em.createNativeQuery("SELECT m.MovementID, m.MovementNumber, m.MovementDate, "
				+ "m.CreatedBy, m.EntryMethod, m.DocumentID, TRIM(CONCAT(COALESCE(u.FirstName, ''), ' ', "
				+ "COALESCE(u.LastName, ''))) FROM t_inventory_movement m "
				+ "LEFT JOIN m_user u ON u.UserName = m.CreatedBy AND (u.Deleted IS NULL OR u.Deleted = 0) "
				+ "WHERE m.MovementType = 'RECEIPT' AND m.AgainstMovementID = :t AND m.Deleted = 0 "
				+ "ORDER BY m.MovementDate, m.MovementID").setParameter("t", id).getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : receipts) {
			Integer receiptId = toInt(r[0]);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("receiptID", receiptId);
			m.put("receiptNo", r[1]);
			m.put("receiptDate", dateStr(r[2]));
			String name = r[6] == null ? "" : r[6].toString().trim();
			m.put("receivedBy", name.isEmpty() ? r[3] : name);
			m.put("entryMethod", r[4]);
			m.put("documentID", r[5] == null ? null : toInt(r[5]));
			List<Map<String, Object>> items = new ArrayList<>();
			for (Object[] l : (List<Object[]>) em.createNativeQuery("SELECT l.AgainstMovementLineID, i.ItemName, "
					+ "l.BatchNo, l.TransferredQuantity, l.ActualQuantity, l.DamagedQuantity, l.DiscrepancyReason, "
					+ "l.Remarks FROM t_inventory_movement_line l LEFT JOIN m_item i ON i.ItemID = l.ItemID "
					+ "WHERE l.MovementID = :r AND l.Deleted = 0 ORDER BY l.MovementLineID").setParameter("r", receiptId)
					.getResultList()) {
				int transferred = toIntOrZero(l[3]);
				int actual = toIntOrZero(l[4]);
				int damaged = toIntOrZero(l[5]);
				Map<String, Object> x = new LinkedHashMap<>();
				x.put("transferItemID", toInt(l[0]));
				x.put("itemName", l[1] == null ? null : l[1].toString().trim());
				x.put("batchNo", l[2]);
				x.put("transferredQty", transferred);
				x.put("actualQty", actual);
				x.put("damagedQty", damaged);
				x.put("shortQty", Math.max(0, transferred - actual - damaged));
				x.put("reason", l[6]);
				x.put("damageRemarks", l[7]);
				items.add(x);
			}
			m.put("items", items);
			out.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("transferID", id);
		res.put("receipts", out);
		return res;
	}

	/* TR4 inventory/transfer/getReceipt: everything to print the Transfer Receipt */
	@Transactional(readOnly = true)
	public Map<String, Object> getTransferReceipt(StockContext ctx, JsonObject body) {
		Integer id = requireInt(body, "transferID");
		Object[] h = transferHeader(id);
		Integer from = toInt(h[4]);
		Integer to = toInt(h[5]);
		if (!support.canSeeStore(ctx, from) && !support.canSeeStore(ctx, to)) {
			throw StockException.forbidden("This transfer belongs to stores outside your location");
		}
		Map<Integer, String[]> stores = support.storeLocations(List.of(from, to));
		boolean showPrice = ctx.canViewPrice && ctx.isLevel(StockContext.NATIONAL);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("transferID", id);
		m.put("transferNo", h[1]);
		m.put("transferDate", dateStr(h[2]));
		m.put("referenceNo", h[3]);
		m.put("status", h[6]);
		m.put("challanNo", h[8]);
		m.put("itemClass", h[9]);
		m.put("remarks", h[10]);
		m.put("fromStore", storeBlock(from, stores.get(from)));
		m.put("toStore", storeBlock(to, stores.get(to)));
		List<Map<String, Object>> items = new ArrayList<>();
		for (Object[] l : transferLines(id)) {
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("transferItemID", toInt(l[0]));
			x.put("itemID", toInt(l[1]));
			x.put("itemName", l[2]);
			x.put("batchNo", l[3]);
			x.put("expiryDate", dateStr(l[4]));
			x.put("quantity", toIntOrZero(l[5]));
			if (showPrice) {
				x.put("unitPrice", money(l[6]));
			}
			items.add(x);
		}
		m.put("items", items);
		return m;
	}

	/* TR5 inventory/transfer/cancel: only while In Transit and nothing received; reverses the ledger */
	@Transactional
	public Map<String, Object> cancelTransfer(StockContext ctx, JsonObject body) {
		requireSender(ctx);
		Integer id = requireInt(body, "transferID");
		String reason = requireStr(body, "reason");
		Object[] h = transferHeader(id);
		if (!normStatus((String) h[6]).equals("IN_TRANSIT")) {
			throw StockException.invalid("Only an In Transit transfer can be cancelled (status: " + h[6] + ")");
		}
		List<Object[]> lines = transferLines(id);
		Map<String, Object> m = new LinkedHashMap<>();
		try {
			var movement = movementService.cancelTransfer(id, reason, ctx.userId, ctx.storeId);
			m.put("indentStatus", movement.getIndentStatus());
		} catch (IllegalArgumentException e) {
			throw StockException.invalid(e.getMessage());
		} catch (IndentException e) {
			throw new StockException(e.getStatusCode() == IndentException.FORBIDDEN ? StockException.FORBIDDEN
					: StockException.VALIDATION, e.getMessage());
		}
		// S9.4: the ledger entry TRANSFER_CANCEL is written by movementService.cancelTransfer
		support.audit(ctx, "INVENTORY_MOVEMENT", id, "CANCEL", "In Transit", "Cancelled - " + reason);
		m.put("transferID", id);
		m.put("status", "Cancelled");
		return m;
	}

	/* ------------------------------------------------------------------ */

	/** [MovementID, MovementNumber, MovementDate, ReferenceNumber, From, To, Status, AgainstIndentID, ChallanNo, ItemClass, Remarks]. */
	Object[] transferHeader(Integer id) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT m.MovementID, m.MovementNumber, m.MovementDate, "
				+ "m.ReferenceNumber, m.FromFacilityID, m.ToFacilityID, m.Status, m.AgainstIndentID, m.ChallanNo, "
				+ "m.ItemClass, m.Remarks FROM t_inventory_movement m WHERE m.MovementID = :id "
				+ "AND m.MovementType = 'TRANSFER' AND m.Deleted = 0").setParameter("id", id).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Transfer " + id + " was not found");
		}
		return rows.get(0);
	}

	/** [MovementLineID, ItemID, ItemName, BatchNo, ExpiryDate, TransferredQuantity, UnitCost]. */
	@SuppressWarnings("unchecked")
	List<Object[]> transferLines(Integer id) {
		return em.createNativeQuery("SELECT l.MovementLineID, l.ItemID, i.ItemName, l.BatchNo, l.ExpiryDate, "
				+ "l.TransferredQuantity, l.UnitCost FROM t_inventory_movement_line l LEFT JOIN m_item i "
				+ "ON i.ItemID = l.ItemID WHERE l.MovementID = :id AND l.Deleted = 0 ORDER BY l.MovementLineID")
				.setParameter("id", id).getResultList();
	}

	private void requireSender(StockContext ctx) {
		support.requireLevel(ctx, "transfer stock (Block / TU can only return stock)", StockContext.NATIONAL,
				StockContext.STATE, StockContext.DISTRICT);
		if (!ctx.approver) {
			throw StockException.forbidden("Only a National, State or District Store Manager can transfer stock");
		}
	}

	private Object single(String sql, Integer id) {
		@SuppressWarnings("unchecked")
		List<Object> rows = em.createNativeQuery(sql).setParameter("id", id).getResultList();
		return rows.isEmpty() ? null : rows.get(0);
	}

	private static Map<String, Object> storeBlock(Integer id, String[] s) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("storeID", id);
		m.put("storeName", s == null ? null : s[0]);
		m.put("stateName", s == null ? null : s[1]);
		m.put("districtName", s == null ? null : s[2]);
		m.put("blockName", s == null ? null : s[3]);
		return m;
	}

	private static String name(Map<Integer, String[]> stores, Integer id) {
		String[] s = stores.get(id);
		return s == null ? null : s[0];
	}

	private static Date requireDate(JsonObject body, String key) {
		Date d = date(body, key);
		if (d == null) {
			throw StockException.invalid(key + " is mandatory");
		}
		return d;
	}

	static Map<String, Object> page(List<Map<String, Object>> items, long totalCount) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("items", items);
		m.put("totalCount", totalCount);
		return m;
	}

	private Boolean suggestionRefColumn;

	/** suggestionRef as {"indentId": 12, "batchID": 9931} -> "12:9931"; a plain string is kept as sent. */
	static String suggestionRef(JsonObject o) {
		if (o == null || !o.has("suggestionRef") || o.get("suggestionRef").isJsonNull()) {
			return null;
		}
		com.google.gson.JsonElement e = o.get("suggestionRef");
		if (e.isJsonObject()) {
			JsonObject r = e.getAsJsonObject();
			Integer indentId = integer(r, "indentId") != null ? integer(r, "indentId") : integer(r, "indentID");
			Integer batchId = integer(r, "batchID") != null ? integer(r, "batchID") : integer(r, "batchId");
			if (indentId == null && batchId == null) {
				return null;
			}
			return (indentId == null ? "" : indentId) + ":" + (batchId == null ? "" : batchId);
		}
		if (e.isJsonPrimitive()) {
			String s = e.getAsString();
			return s.isBlank() ? null : s;
		}
		return null;
	}

	/** t_inventory_movement_line.SuggestionRef exists once db/inventory_suggestions.sql has run. */
	private boolean hasSuggestionRef() {
		if (suggestionRefColumn == null) {
			suggestionRefColumn = ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS "
					+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_inventory_movement_line' "
					+ "AND COLUMN_NAME = 'SuggestionRef'").getSingleResult()).intValue() > 0;
		}
		return suggestionRefColumn;
	}
}
