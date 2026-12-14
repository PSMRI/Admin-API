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
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.requireStr;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.timestampStr;
import static com.iemr.admin.service.stockmovement.StockSupport.toDate;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** 3.6 Local Purchase + approval (LP1 - LP5) and 3.7 Issue to Camp (IC1 - IC3). */
@Service
public class StockLocalService {

	private static final long LP_INVOICE_MAX = 5L * 1024 * 1024;

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;
	private final StockDocumentService documents;
	private final StockLookupService lookups;

	public StockLocalService(StockSupport support, StockDocumentService documents, StockLookupService lookups) {
		this.support = support;
		this.documents = documents;
		this.lookups = lookups;
	}

	/* ================================================================== */
	/* 3.6 Local Purchase (District, Block / TU) */
	/* ================================================================== */

	/* LP1 inventory/localPurchase/uploadInvoice: PDF or image, max 5 MB */
	@Transactional
	public Map<String, Object> uploadInvoice(StockContext ctx, MultipartFile file) {
		requirePurchaser(ctx);
		Integer id = documents.store(ctx, StockDocumentService.LP_INVOICE, null, file, LP_INVOICE_MAX,
				Set.of("pdf", "jpg", "jpeg", "png"));
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("documentID", id);
		return m;
	}

	/* LP2 inventory/localPurchase/save: Pending; adds no stock until approved */
	@Transactional
	public Map<String, Object> saveLocalPurchase(StockContext ctx, JsonObject body) {
		requirePurchaser(ctx);
		if (ctx.parentStoreId == null) {
			throw StockException.invalid(ctx.storeName + " has no store above it to approve the purchase");
		}
		String itemClass = StockSupport.normalizeItemClass(requireStr(body, "itemClass"));
		Integer manufacturerId = requireInt(body, "manufacturerID");
		Integer supplierId = requireInt(body, "supplierID");
		String invoiceNo = requireStr(body, "invoiceNo");
		Date invoiceDate = date(body, "invoiceDate");
		if (invoiceDate == null) {
			throw StockException.invalid("invoiceDate is mandatory");
		}
		StockSupport.notFuture(invoiceDate, "invoiceDate");
		BigDecimal invoiceCost = decimal(body, "invoiceCost");
		if (invoiceCost == null || invoiceCost.signum() < 0) {
			throw StockException.invalid("invoiceCost is mandatory and cannot be negative");
		}
		Integer documentId = integer(body, "invoiceDocumentID");
		StockDocumentService.StoredDocument doc = documentId == null ? null : documents.load(documentId);
		if (doc == null || !StockDocumentService.LP_INVOICE.equals(doc.docType) || !ctx.storeId.equals(doc.facilityId)
				|| doc.refId != null) {
			throw StockException.invalid("invoiceDocumentID must be an invoice copy uploaded by your store (LP1) "
					+ "and not used by another purchase");
		}
		requireActive("SELECT COUNT(*) FROM m_manufacturer m WHERE m.ManufacturerID = :id "
				+ "AND (m.Deleted IS NULL OR m.Deleted = 0)", manufacturerId, "Manufacturer");
		@SuppressWarnings("unchecked")
		List<Object[]> sup = em.createNativeQuery("SELECT s.SupplierCode, s.StateID FROM m_supplier s "
				+ "WHERE s.SupplierID = :id AND (s.Deleted IS NULL OR s.Deleted = 0)").setParameter("id", supplierId)
				.getResultList();
		if (sup.isEmpty()) {
			throw StockException.invalid("Supplier " + supplierId + " was not found");
		}
		String code = (String) sup.get(0)[0];
		if (code != null && code.startsWith("LOCAL-") && !java.util.Objects.equals(toInt(sup.get(0)[1]), ctx.stateId)) {
			throw StockException.invalid("This local supplier belongs to another state");
		}
		Number dup = (Number) em.createNativeQuery("SELECT COUNT(*) FROM t_local_purchase lp WHERE lp.SupplierID = :s "
				+ "AND LOWER(lp.InvoiceNo) = LOWER(:n) AND lp.ApprovalStatus <> 'Rejected' AND lp.Deleted = 0")
				.setParameter("s", supplierId).setParameter("n", invoiceNo).getSingleResult();
		if (dup.intValue() > 0) {
			throw StockException.invalid("Invoice " + invoiceNo + " of this supplier is already entered");
		}

		List<JsonObject> items = array(body, "items");
		if (items.isEmpty()) {
			throw StockException.invalid("At least one item line is required");
		}
		Set<Integer> itemIds = new HashSet<>();
		items.forEach(i -> itemIds.add(requireInt(i, "itemID")));
		Map<Integer, Object[]> itemInfo = support.items(itemIds);
		int totalQty = 0;
		// L1: lineAmount on every line = per-item cost per line (line amount / quantity); on none =
		// the invoice cost split by quantity, as before
		long withAmount = items.stream().filter(i -> decimal(i, "lineAmount") != null).count();
		if (withAmount > 0 && withAmount < items.size()) {
			throw StockException.invalid("Send lineAmount on every line, or on none");
		}
		boolean perLine = withAmount > 0;
		BigDecimal linesTotal = BigDecimal.ZERO;
		for (JsonObject i : items) {
			Integer itemId = requireInt(i, "itemID");
			support.requireItemOfClass(itemInfo, itemId, itemClass);
			if (perLine) {
				BigDecimal amount = decimal(i, "lineAmount");
				if (amount.signum() < 0) {
					throw StockException.invalid("lineAmount must be zero or more for " + itemInfo.get(itemId)[0]);
				}
				linesTotal = linesTotal.add(money(amount));
			}
			int qty = requireInt(i, "quantity");
			if (qty <= 0) {
				throw StockException.invalid("Quantity must be greater than zero for " + itemInfo.get(itemId)[0]);
			}
			if (StockSupport.isMedicines(itemClass)) {
				Date expiry = date(i, "expiryDate");
				if (str(i, "batchNo") == null || expiry == null || !expiry.toLocalDate().isAfter(LocalDate.now())) {
					throw StockException.invalid("Batch number and a future expiry date are mandatory for medicine "
							+ itemInfo.get(itemId)[0]);
				}
			}
			totalQty += qty;
		}
		// one invoice cost, several lines: split by quantity (BRD open question)
		BigDecimal perItemCost = invoiceCost.divide(BigDecimal.valueOf(totalQty), 4, RoundingMode.HALF_UP);

		String number = support.nextNumber("LP", ctx);
		em.createNativeQuery("INSERT INTO t_local_purchase (LocalPurchaseNo, PurchasingFacilityID, ApproverFacilityID, "
				+ "ItemClass, ManufacturerID, SupplierID, InvoiceNo, InvoiceDate, InvoiceCost, PerItemCost, "
				+ "InvoiceDocumentID, ApprovalStatus, Deleted, CreatedBy) VALUES (:n, :p, :a, :ic, :m, :s, :in, :id, :c, "
				+ ":pc, :doc, 'Pending', 0, :u)").setParameter("n", number).setParameter("p", ctx.storeId)
				.setParameter("a", ctx.parentStoreId).setParameter("ic", itemClass).setParameter("m", manufacturerId)
				.setParameter("s", supplierId).setParameter("in", invoiceNo).setParameter("id", invoiceDate)
				.setParameter("c", money(invoiceCost)).setParameter("pc", perItemCost).setParameter("doc", documentId)
				.setParameter("u", ctx.userName).executeUpdate();
		Integer id = support.lastInsertId();
		for (JsonObject i : items) {
			BigDecimal lineCost = perLine ? decimal(i, "lineAmount").divide(
					BigDecimal.valueOf(requireInt(i, "quantity")), 4, RoundingMode.HALF_UP) : perItemCost;
			em.createNativeQuery("INSERT INTO t_local_purchase_line (LocalPurchaseID, ItemID, Quantity, BatchNo, "
					+ "ExpiryDate, UnitCost, Deleted) VALUES (:lp, :i, :q, :b, :e, :c, 0)").setParameter("lp", id)
					.setParameter("i", requireInt(i, "itemID")).setParameter("q", requireInt(i, "quantity"))
					.setParameter("b", str(i, "batchNo")).setParameter("e", date(i, "expiryDate"))
					.setParameter("c", lineCost).executeUpdate();
		}
		documents.linkToRef(documentId, id);
		support.audit(ctx, "LOCAL_PURCHASE", id, "SAVE", null, "Pending");

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("localPurchaseID", id);
		m.put("localPurchaseNo", number);
		m.put("approvalStatus", "Pending");
		if (ctx.canViewPrice) {
			m.put("perItemCost", perItemCost.setScale(2, RoundingMode.HALF_UP));
		}
		if (perLine && ctx.canViewPrice) {
			m.put("totalLineAmount", money(linesTotal));
			m.put("invoiceCostMismatch", money(invoiceCost).compareTo(money(linesTotal)) != 0);
		}
		return m;
	}

	/* LP3 inventory/localPurchase/list: Mine or ForApproval */
	@Transactional(readOnly = true)
	public Map<String, Object> listLocalPurchases(StockContext ctx, JsonObject body) {
		String direction = requireStr(body, "direction");
		boolean mine = direction.equalsIgnoreCase("Mine");
		if (!mine && !direction.equalsIgnoreCase("ForApproval")) {
			throw StockException.invalid("direction must be Mine or ForApproval");
		}
		String status = str(body, "status");
		Date from = date(body, "fromDate");
		Date to = date(body, "toDate");
		StringBuilder where = new StringBuilder(" WHERE lp.Deleted = 0 AND lp."
				+ (mine ? "PurchasingFacilityID" : "ApproverFacilityID") + " = :store");
		if (status != null) {
			where.append(" AND UPPER(lp.ApprovalStatus) = UPPER(:st)");
		}
		if (from != null) {
			where.append(" AND DATE(lp.CreatedDate) >= :from");
		}
		if (to != null) {
			where.append(" AND DATE(lp.CreatedDate) <= :to");
		}
		int pageNo = StockSupport.pageNo(body);
		int pageSize = StockSupport.pageSize(body);
		Query count = em.createNativeQuery("SELECT COUNT(*) FROM t_local_purchase lp" + where);
		Query q = em.createNativeQuery(lpSelect() + where + " ORDER BY lp.CreatedDate DESC, lp.LocalPurchaseID DESC "
				+ "LIMIT :off, :size");
		for (Query x : List.of(count, q)) {
			x.setParameter("store", ctx.storeId);
			if (status != null) {
				x.setParameter("st", status);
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
			items.add(lpHeader((Object[]) r, ctx.canViewPrice));
		}
		return StockTransferService.page(items, ((Number) count.getSingleResult()).longValue());
	}

	/* LP4 inventory/localPurchase/getByID: header, lines, invoice file and approval history */
	@Transactional(readOnly = true)
	public Map<String, Object> getLocalPurchase(StockContext ctx, JsonObject body) {
		Integer id = requireInt(body, "localPurchaseID");
		Object[] h = lpRow(id, false);
		requirePurchaserOrApprover(ctx, h);
		Map<String, Object> m = lpHeader(h, ctx.canViewPrice);
		@SuppressWarnings("unchecked")
		List<Object[]> lines = em.createNativeQuery("SELECT l.LocalPurchaseLineID, l.ItemID, i.ItemCode, i.ItemName, "
				+ "l.Quantity, l.BatchNo, l.ExpiryDate, l.UnitCost FROM t_local_purchase_line l LEFT JOIN m_item i "
				+ "ON i.ItemID = l.ItemID WHERE l.LocalPurchaseID = :id AND l.Deleted = 0 ORDER BY l.LocalPurchaseLineID")
				.setParameter("id", id).getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] l : lines) {
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("localPurchaseLineID", toInt(l[0]));
			x.put("itemID", toInt(l[1]));
			x.put("itemCode", l[2]);
			x.put("itemName", l[3]);
			x.put("quantity", toIntOrZero(l[4]));
			x.put("batchNo", l[5]);
			x.put("expiryDate", dateStr(l[6]));
			if (ctx.canViewPrice) {
				x.put("perItemCost", money(l[7]));
			}
			out.add(x);
		}
		m.put("items", out);
		StockDocumentService.StoredDocument doc = documents.load(toInt(h[11]));
		Map<String, Object> file = new LinkedHashMap<>();
		file.put("documentID", toInt(h[11]));
		file.put("fileName", doc == null ? null : doc.fileName);
		file.put("downloadUrl", "inventory/document/download");
		m.put("invoiceFile", file);
		@SuppressWarnings("unchecked")
		List<Object[]> history = em.createNativeQuery("SELECT a.Action, a.OldValue, a.NewValue, a.CreatedBy, "
				+ "a.CreatedDate FROM t_inventory_audit a WHERE a.EntityType = 'LOCAL_PURCHASE' AND a.EntityID = :id "
				+ "ORDER BY a.AuditID").setParameter("id", id).getResultList();
		List<Map<String, Object>> hist = new ArrayList<>();
		for (Object[] a : history) {
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("action", a[0]);
			x.put("fromStatus", a[1]);
			x.put("toStatus", a[2]);
			x.put("by", a[3]);
			x.put("date", timestampStr(a[4]));
			hist.add(x);
		}
		m.put("approvalHistory", hist);
		return m;
	}

	/* LP5 inventory/localPurchase/approve: only the store directly above; stock IN on Approve */
	@Transactional
	public Map<String, Object> approveLocalPurchase(StockContext ctx, JsonObject body) {
		Integer id = requireInt(body, "localPurchaseID");
		String action = requireStr(body, "action");
		boolean approve = action.equalsIgnoreCase("Approve");
		if (!approve && !action.equalsIgnoreCase("Reject")) {
			throw StockException.invalid("action must be Approve or Reject");
		}
		String reason = str(body, "reason");
		if (!approve && reason == null) {
			throw StockException.invalid("reason is mandatory to reject");
		}
		Object[] h = lpRow(id, true);
		if (!ctx.storeId.equals(toInt(h[3]))) {
			throw StockException.forbidden("Only the store directly above the purchasing store can approve it");
		}
		if (!ctx.approver) {
			throw StockException.forbidden("Only a District or State Store Manager can approve a local purchase");
		}
		if (!"Pending".equalsIgnoreCase((String) h[12])) {
			throw StockException.invalid("Local purchase " + h[1] + " is already " + h[12]);
		}
		String newStatus = approve ? "Approved" : "Rejected";
		if (approve) {
			Integer purchaser = toInt(h[2]);
			@SuppressWarnings("unchecked")
			List<Object[]> lines = em.createNativeQuery("SELECT l.ItemID, l.Quantity, l.BatchNo, l.ExpiryDate, l.UnitCost "
					+ "FROM t_local_purchase_line l WHERE l.LocalPurchaseID = :id AND l.Deleted = 0")
					.setParameter("id", id).getResultList();
			for (Object[] l : lines) {
				BigDecimal cost = l[4] == null ? null : new BigDecimal(l[4].toString());
				Date expiry = toDate(l[3]);
				support.addStock(purchaser, toInt(l[0]), (String) l[2], expiry, toIntOrZero(l[1]), cost,
						"localPurchase", id, ctx.userName);
				support.ledger(purchaser, toInt(l[0]), (String) l[2], expiry, "LOCAL_PURCHASE", toIntOrZero(l[1]), 0,
						cost, "LOCAL_PURCHASE", id, (String) h[1], ctx.userName);
			}
		}
		em.createNativeQuery("UPDATE t_local_purchase SET ApprovalStatus = :s, Reason = :r, ActionBy = :u, "
				+ "ActionDate = NOW() WHERE LocalPurchaseID = :id").setParameter("s", newStatus).setParameter("r", reason)
				.setParameter("u", ctx.userName).setParameter("id", id).executeUpdate();
		support.audit(ctx, "LOCAL_PURCHASE", id, approve ? "APPROVE" : "REJECT", "Pending",
				newStatus + (reason == null ? "" : " - " + reason));
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("localPurchaseID", id);
		m.put("approvalStatus", newStatus);
		return m;
	}

	private static String lpSelect() {
		return "SELECT lp.LocalPurchaseID, lp.LocalPurchaseNo, lp.PurchasingFacilityID, lp.ApproverFacilityID, "
				+ "lp.ItemClass, lp.ManufacturerID, m.ManufacturerName, lp.SupplierID, s.SupplierName, lp.InvoiceNo, "
				+ "lp.InvoiceDate, lp.InvoiceDocumentID, lp.ApprovalStatus, lp.InvoiceCost, lp.PerItemCost, lp.Reason, "
				+ "lp.ActionBy, lp.ActionDate, lp.CreatedBy, lp.CreatedDate, pf.FacilityName, "
				+ "(SELECT COUNT(*) FROM t_local_purchase_line l WHERE l.LocalPurchaseID = lp.LocalPurchaseID AND l.Deleted = 0), "
				+ "(SELECT SUM(l.Quantity) FROM t_local_purchase_line l WHERE l.LocalPurchaseID = lp.LocalPurchaseID AND l.Deleted = 0) "
				+ "FROM t_local_purchase lp LEFT JOIN m_manufacturer m ON m.ManufacturerID = lp.ManufacturerID "
				+ "LEFT JOIN m_supplier s ON s.SupplierID = lp.SupplierID "
				+ "LEFT JOIN m_facility pf ON pf.FacilityID = lp.PurchasingFacilityID";
	}

	/** S9.2: invoice cost and per-item cost only for price roles (National). */
	private static Map<String, Object> lpHeader(Object[] r, boolean showPrice) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("localPurchaseID", toInt(r[0]));
		m.put("localPurchaseNo", r[1]);
		m.put("purchasingStoreID", toInt(r[2]));
		m.put("purchasingStoreName", r[20]);
		m.put("approverStoreID", toInt(r[3]));
		m.put("itemClass", r[4]);
		m.put("manufacturerID", toInt(r[5]));
		m.put("manufacturerName", r[6]);
		m.put("supplierID", toInt(r[7]));
		m.put("supplierName", r[8]);
		m.put("invoiceNo", r[9]);
		m.put("invoiceDate", dateStr(r[10]));
		m.put("invoiceDocumentID", toInt(r[11]));
		m.put("approvalStatus", r[12]);
		if (showPrice) {
			m.put("invoiceCost", money(r[13]));
			m.put("perItemCost", money(r[14]));
		}
		m.put("reason", r[15]);
		m.put("actionBy", r[16]);
		m.put("actionDate", timestampStr(r[17]));
		m.put("createdBy", r[18]);
		m.put("createdDate", timestampStr(r[19]));
		m.put("lineCount", toIntOrZero(r[21]));
		m.put("totalQuantity", toIntOrZero(r[22]));
		return m;
	}

	private Object[] lpRow(Integer id, boolean lock) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery(lpSelect() + " WHERE lp.LocalPurchaseID = :id AND lp.Deleted = 0"
				+ (lock ? " FOR UPDATE" : "")).setParameter("id", id).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Local purchase " + id + " was not found");
		}
		return rows.get(0);
	}

	private void requirePurchaser(StockContext ctx) {
		support.requireLevel(ctx, "enter a local purchase", StockContext.DISTRICT, StockContext.BLOCK);
		if (!ctx.requester && !ctx.approver) {
			throw StockException.forbidden("Only a District Store Manager or a Block / TU Store User can enter a "
					+ "local purchase");
		}
	}

	private void requirePurchaserOrApprover(StockContext ctx, Object[] h) {
		if (ctx.globalViewer) {
			return;
		}
		if (!ctx.hasStore() || !(ctx.storeId.equals(toInt(h[2])) || ctx.storeId.equals(toInt(h[3]))
				|| support.canSeeStore(ctx, toInt(h[2])))) {
			throw StockException.forbidden("This local purchase belongs to a store outside your location");
		}
	}

	private void requireActive(String sql, Integer id, String what) {
		Number n = (Number) em.createNativeQuery(sql).setParameter("id", id).getSingleResult();
		if (n.intValue() == 0) {
			throw StockException.invalid(what + " " + id + " was not found");
		}
	}

	/* ================================================================== */
	/* 3.7 Issue to Camp (Block / TU) */
	/* ================================================================== */

	/* IC1 inventory/campIssue/save */
	@Transactional
	public Map<String, Object> saveCampIssue(StockContext ctx, JsonObject body) {
		requireCampIssuer(ctx);
		Integer campId = requireInt(body, "campID");
		if (lookups.campRows(ctx.storeId, campId).isEmpty()) {
			throw StockException.invalid("Camp " + campId + " does not belong to your Block / TU");
		}
		Date issueDate = date(body, "issueDate");
		if (issueDate == null) {
			throw StockException.invalid("issueDate is mandatory");
		}
		StockSupport.notFuture(issueDate, "issueDate");
		Integer persons = integer(body, "personsScreened");
		Integer tests = integer(body, "testsDone");
		if ((persons != null && persons < 0) || (tests != null && tests < 0)) {
			throw StockException.invalid("personsScreened and testsDone cannot be negative");
		}
		List<JsonObject> items = array(body, "items");
		if (items.isEmpty()) {
			throw StockException.invalid("At least one item line is required");
		}
		Map<String, Integer> totals = new LinkedHashMap<>();
		for (JsonObject i : items) {
			Integer itemId = requireInt(i, "itemID");
			String batchNo = requireStr(i, "batchNo");
			int issued = requireInt(i, "quantityIssued");
			int returned = integer(i, "returnedQty") == null ? 0 : integer(i, "returnedQty");
			if (issued <= 0) {
				throw StockException.invalid("quantityIssued must be greater than zero for item " + itemId);
			}
			if (returned < 0 || returned > issued) {
				throw StockException.invalid("returnedQty must be between 0 and quantityIssued for item " + itemId);
			}
			totals.merge(itemId + "|" + batchNo, issued, Integer::sum);
		}
		Map<String, StockSupport.Taken> taken = new HashMap<>();
		for (Map.Entry<String, Integer> t : totals.entrySet()) {
			String[] k = t.getKey().split("\\|", 2);
			taken.put(t.getKey(), support.takeStock(ctx.storeId, Integer.valueOf(k[0]), k[1], t.getValue(), "Issue"));
		}

		String number = support.nextNumber("ISS", ctx);
		em.createNativeQuery("INSERT INTO t_camp_issue (CampIssueNo, FacilityID, CampID, IssueDate, PersonsScreened, "
				+ "TestsDone, Remarks, Deleted, CreatedBy) VALUES (:n, :f, :c, :d, :p, :t, :r, 0, :u)")
				.setParameter("n", number).setParameter("f", ctx.storeId).setParameter("c", campId)
				.setParameter("d", issueDate).setParameter("p", persons).setParameter("t", tests)
				.setParameter("r", str(body, "remarks")).setParameter("u", ctx.userName).executeUpdate();
		Integer id = support.lastInsertId();
		List<Map<String, Object>> out = new ArrayList<>();
		for (JsonObject i : items) {
			Integer itemId = requireInt(i, "itemID");
			String batchNo = requireStr(i, "batchNo");
			int issued = requireInt(i, "quantityIssued");
			int returned = integer(i, "returnedQty") == null ? 0 : integer(i, "returnedQty");
			StockSupport.Taken tk = taken.get(itemId + "|" + batchNo);
			em.createNativeQuery("INSERT INTO t_camp_issue_line (CampIssueID, ItemID, BatchNo, ExpiryDate, "
					+ "QuantityIssued, ReturnedQty, UnitCost, Deleted) VALUES (:ci, :i, :b, :e, :q, :r, :c, 0)")
					.setParameter("ci", id).setParameter("i", itemId).setParameter("b", batchNo)
					.setParameter("e", tk.expiryDate).setParameter("q", issued).setParameter("r", returned)
					.setParameter("c", tk.unitCost).executeUpdate();
			support.ledger(ctx.storeId, itemId, batchNo, tk.expiryDate, "CAMP_ISSUE", 0, issued, tk.unitCost,
					"CAMP_ISSUE", id, number, ctx.userName);
			if (returned > 0) {
				support.addStock(ctx.storeId, itemId, batchNo, tk.expiryDate, returned, tk.unitCost, "campReturn", id,
						ctx.userName);
				support.ledger(ctx.storeId, itemId, batchNo, tk.expiryDate, "CAMP_RETURN", returned, 0, tk.unitCost,
						"CAMP_ISSUE", id, number, ctx.userName);
			}
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("itemID", itemId);
			x.put("batchNo", batchNo);
			x.put("consumedQty", issued - returned);
			out.add(x);
		}
		support.audit(ctx, "CAMP_ISSUE", id, "SAVE", null, number);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("campIssueID", id);
		m.put("campIssueNo", number);
		m.put("items", out);
		return m;
	}

	/* IC2 inventory/campIssue/updateReturn: unused items brought back after the issue was saved */
	@Transactional
	public Map<String, Object> updateCampReturn(StockContext ctx, JsonObject body) {
		requireCampIssuer(ctx);
		Integer id = requireInt(body, "campIssueID");
		@SuppressWarnings("unchecked")
		List<Object[]> head = em.createNativeQuery("SELECT c.CampIssueID, c.CampIssueNo, c.FacilityID FROM t_camp_issue c "
				+ "WHERE c.CampIssueID = :id AND c.Deleted = 0 FOR UPDATE").setParameter("id", id).getResultList();
		if (head.isEmpty()) {
			throw StockException.invalid("Camp issue " + id + " was not found");
		}
		if (!ctx.storeId.equals(toInt(head.get(0)[2]))) {
			throw StockException.forbidden("This camp issue belongs to another store");
		}
		String number = (String) head.get(0)[1];
		List<JsonObject> items = array(body, "items");
		if (items.isEmpty()) {
			throw StockException.invalid("At least one item line is required");
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (JsonObject i : items) {
			Integer lineId = requireInt(i, "campIssueItemID");
			int newReturned = requireInt(i, "returnedQty");
			@SuppressWarnings("unchecked")
			List<Object[]> rows = em.createNativeQuery("SELECT l.ItemID, l.BatchNo, l.ExpiryDate, l.QuantityIssued, "
					+ "l.ReturnedQty, l.UnitCost FROM t_camp_issue_line l WHERE l.CampIssueLineID = :l "
					+ "AND l.CampIssueID = :c AND l.Deleted = 0 FOR UPDATE").setParameter("l", lineId).setParameter("c", id)
					.getResultList();
			if (rows.isEmpty()) {
				throw StockException.invalid("Camp issue line " + lineId + " is not part of " + number);
			}
			Object[] l = rows.get(0);
			int issued = toIntOrZero(l[3]);
			int oldReturned = toIntOrZero(l[4]);
			if (newReturned > issued) {
				throw StockException.invalid("returnedQty cannot be more than the issued quantity (" + issued + ")");
			}
			if (newReturned < oldReturned) {
				throw StockException.invalid("returnedQty cannot be reduced below the already returned " + oldReturned);
			}
			int delta = newReturned - oldReturned;
			if (delta > 0) {
				BigDecimal cost = l[5] == null ? null : new BigDecimal(l[5].toString());
				support.addStock(ctx.storeId, toInt(l[0]), (String) l[1], toDate(l[2]), delta, cost, "campReturn", id,
						ctx.userName);
				support.ledger(ctx.storeId, toInt(l[0]), (String) l[1], toDate(l[2]), "CAMP_RETURN", delta, 0, cost,
						"CAMP_ISSUE", id, number, ctx.userName);
				em.createNativeQuery("UPDATE t_camp_issue_line SET ReturnedQty = :r WHERE CampIssueLineID = :l")
						.setParameter("r", newReturned).setParameter("l", lineId).executeUpdate();
			}
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("campIssueItemID", lineId);
			x.put("quantityIssued", issued);
			x.put("returnedQty", newReturned);
			x.put("consumedQty", issued - newReturned);
			out.add(x);
		}
		support.audit(ctx, "CAMP_ISSUE", id, "RETURN", null, number);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("campIssueID", id);
		m.put("items", out);
		return m;
	}

	/* IC3 inventory/campIssue/list */
	@Transactional(readOnly = true)
	public Map<String, Object> listCampIssues(StockContext ctx, JsonObject body) {
		requireCampIssuer(ctx);
		Integer campId = integer(body, "campID");
		Date from = date(body, "fromDate");
		Date to = date(body, "toDate");
		StringBuilder where = new StringBuilder(" WHERE c.Deleted = 0 AND c.FacilityID = :store");
		if (campId != null) {
			where.append(" AND c.CampID = :camp");
		}
		if (from != null) {
			where.append(" AND c.IssueDate >= :from");
		}
		if (to != null) {
			where.append(" AND c.IssueDate <= :to");
		}
		int pageNo = StockSupport.pageNo(body);
		int pageSize = StockSupport.pageSize(body);
		Query count = em.createNativeQuery("SELECT COUNT(*) FROM t_camp_issue c" + where);
		Query q = em.createNativeQuery("SELECT c.CampIssueID, c.CampIssueNo, c.CampID, f.FacilityName, c.IssueDate, "
				+ "c.PersonsScreened, c.TestsDone, c.Remarks, c.CreatedBy FROM t_camp_issue c "
				+ "LEFT JOIN m_facility f ON f.FacilityID = c.CampID" + where
				+ " ORDER BY c.IssueDate DESC, c.CampIssueID DESC LIMIT :off, :size");
		for (Query x : List.of(count, q)) {
			x.setParameter("store", ctx.storeId);
			if (campId != null) {
				x.setParameter("camp", campId);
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
			Object[] c = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("campIssueID", toInt(c[0]));
			m.put("campIssueNo", c[1]);
			m.put("campID", toInt(c[2]));
			m.put("campName", c[3]);
			m.put("issueDate", dateStr(c[4]));
			m.put("personsScreened", toInt(c[5]));
			m.put("testsDone", toInt(c[6]));
			m.put("remarks", c[7]);
			m.put("createdBy", c[8]);
			@SuppressWarnings("unchecked")
			List<Object[]> lines = em.createNativeQuery("SELECT l.CampIssueLineID, l.ItemID, i.ItemName, l.BatchNo, "
					+ "l.QuantityIssued, l.ReturnedQty FROM t_camp_issue_line l LEFT JOIN m_item i ON i.ItemID = l.ItemID "
					+ "WHERE l.CampIssueID = :id AND l.Deleted = 0 ORDER BY l.CampIssueLineID")
					.setParameter("id", toInt(c[0])).getResultList();
			int issued = 0;
			int returned = 0;
			List<Map<String, Object>> ls = new ArrayList<>();
			for (Object[] l : lines) {
				Map<String, Object> x = new LinkedHashMap<>();
				x.put("campIssueItemID", toInt(l[0]));
				x.put("itemID", toInt(l[1]));
				x.put("itemName", l[2]);
				x.put("batchNo", l[3]);
				x.put("quantityIssued", toIntOrZero(l[4]));
				x.put("returnedQty", toIntOrZero(l[5]));
				x.put("consumedQty", toIntOrZero(l[4]) - toIntOrZero(l[5]));
				issued += toIntOrZero(l[4]);
				returned += toIntOrZero(l[5]);
				ls.add(x);
			}
			m.put("issuedQty", issued);
			m.put("returnedQty", returned);
			m.put("consumedQty", issued - returned);
			m.put("items", ls);
			items.add(m);
		}
		return StockTransferService.page(items, ((Number) count.getSingleResult()).longValue());
	}

	private void requireCampIssuer(StockContext ctx) {
		support.requireLevel(ctx, "issue to a camp", StockContext.BLOCK);
		if (!ctx.requester && !ctx.approver) {
			throw StockException.forbidden("Only a Block / TU Store User can issue to a camp");
		}
	}
}
