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

import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.requireStr;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * S9.4: stock adjustment (damage, expiry, loss) and ledger reversal. A ledger entry is never
 * changed or deleted; a correction is a reversal entry with RefType REVERSAL and RefID = the
 * reversed LedgerID. OQ-13 (no adjustment form in the BRD) is still open: this is the API only.
 */
@Service
public class StockAdjustmentService {

	static final List<String> TYPES = List.of("DAMAGE", "EXPIRY", "LOSS");

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	public StockAdjustmentService(StockSupport support) {
		this.support = support;
	}

	/** POST inventory/adjustment/save: takes damaged / expired / lost stock out of the caller's store. */
	@Transactional
	public Map<String, Object> saveAdjustment(StockContext ctx, JsonObject body) {
		requireTable();
		String type = requireStr(body, "adjustmentType").trim().toUpperCase(Locale.ROOT);
		if (!TYPES.contains(type)) {
			throw StockException.invalid("adjustmentType must be Damage, Expiry or Loss");
		}
		Integer itemId = requireInt(body, "itemID");
		String batchNo = str(body, "batchNo");
		int qty = requireInt(body, "quantity");
		if (qty <= 0) {
			throw StockException.invalid("quantity must be greater than zero");
		}
		String reason = requireStr(body, "reason");
		Map<Integer, Object[]> items = support.items(List.of(itemId));
		if (!items.containsKey(itemId)) {
			throw StockException.invalid("Item " + itemId + " was not found or is inactive");
		}
		StockSupport.Taken tk = support.takeStock(ctx.storeId, itemId, batchNo, qty, "Adjustment");
		String number = support.nextNumber("ADJ", ctx);
		em.createNativeQuery("INSERT INTO t_stock_adjustment (AdjustmentNo, FacilityID, ItemID, BatchNo, ExpiryDate, "
				+ "AdjustmentType, Quantity, Reason, CreatedBy) VALUES (:n, :f, :i, :b, :e, :t, :q, :r, :u)")
				.setParameter("n", number).setParameter("f", ctx.storeId).setParameter("i", itemId)
				.setParameter("b", batchNo).setParameter("e", tk.expiryDate).setParameter("t", type)
				.setParameter("q", qty).setParameter("r", reason).setParameter("u", ctx.userName).executeUpdate();
		Integer id = support.lastInsertId();
		support.ledger(ctx.storeId, itemId, batchNo, tk.expiryDate, "ADJUSTMENT", 0, qty, tk.unitCost, "ADJUSTMENT", id,
				number, ctx.userName);
		Integer ledgerId = support.lastInsertId();
		support.audit(ctx, "STOCK_ADJUSTMENT", id, "SAVE", null,
				type + " " + qty + " of item " + itemId + (batchNo == null ? "" : " batch " + batchNo) + " - " + reason);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("adjustmentID", id);
		m.put("adjustmentNo", number);
		m.put("ledgerID", ledgerId);
		m.put("adjustmentType", type);
		m.put("quantity", qty);
		return m;
	}

	/** POST inventory/adjustment/list: adjustments of a store (own location and below). */
	@Transactional(readOnly = true)
	public Map<String, Object> listAdjustments(StockContext ctx, JsonObject body) {
		requireTable();
		Integer facilityId = integer(body, "facilityID");
		Integer store = facilityId == null ? ctx.storeId : facilityId;
		if (store == null) {
			throw StockException.invalid("facilityID is mandatory for a user without a store");
		}
		support.requireVisible(ctx, store, "Store " + store);
		Date from = StockSupport.date(body, "fromDate");
		Date to = StockSupport.date(body, "toDate");
		StringBuilder where = new StringBuilder(" WHERE a.FacilityID = :f");
		if (from != null) {
			where.append(" AND DATE(a.CreatedDate) >= :from");
		}
		if (to != null) {
			where.append(" AND DATE(a.CreatedDate) <= :to");
		}
		Query q = em.createNativeQuery("SELECT a.AdjustmentID, a.AdjustmentNo, a.CreatedDate, a.ItemID, TRIM(i.ItemName), "
				+ "a.BatchNo, a.ExpiryDate, a.AdjustmentType, a.Quantity, a.Reason, a.CreatedBy, "
				+ "(SELECT l.LedgerID FROM t_stock_ledger l WHERE l.RefType = 'ADJUSTMENT' AND l.RefID = a.AdjustmentID "
				+ "  ORDER BY l.LedgerID LIMIT 1), "
				+ "(SELECT COUNT(*) FROM t_stock_ledger r WHERE r.RefType = 'REVERSAL' AND r.RefID = "
				+ "  (SELECT l2.LedgerID FROM t_stock_ledger l2 WHERE l2.RefType = 'ADJUSTMENT' AND l2.RefID = a.AdjustmentID "
				+ "   ORDER BY l2.LedgerID LIMIT 1)) "
				+ "FROM t_stock_adjustment a LEFT JOIN m_item i ON i.ItemID = a.ItemID" + where
				+ " ORDER BY a.CreatedDate DESC, a.AdjustmentID DESC").setParameter("f", store);
		if (from != null) {
			q.setParameter("from", from);
		}
		if (to != null) {
			q.setParameter("to", to);
		}
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] a = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("adjustmentID", toInt(a[0]));
			m.put("adjustmentNo", a[1]);
			m.put("date", StockSupport.timestampStr(a[2]));
			m.put("itemID", toInt(a[3]));
			m.put("itemName", a[4]);
			m.put("batchNo", a[5]);
			m.put("expiryDate", StockSupport.dateStr(a[6]));
			m.put("adjustmentType", a[7]);
			m.put("quantity", toIntOrZero(a[8]));
			m.put("reason", a[9]);
			m.put("createdBy", a[10]);
			m.put("ledgerID", toInt(a[11]));
			m.put("reversed", toIntOrZero(a[12]) > 0);
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", store);
		res.put("rows", rows);
		return res;
	}

	/**
	 * POST inventory/ledger/reverse: correction of an adjustment entry of the caller's store. Writes
	 * the opposite ledger entry (RefType REVERSAL, RefID = reversed LedgerID) and puts the stock
	 * back. Transfers, receipts and camp issues are corrected with their own cancel / return.
	 */
	@Transactional
	public Map<String, Object> reverse(StockContext ctx, JsonObject body) {
		Integer ledgerId = requireInt(body, "ledgerID");
		String reason = requireStr(body, "reason");
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT l.LedgerID, l.FacilityID, l.ItemID, l.BatchNo, l.ExpiryDate, "
				+ "l.MovementType, l.InQty, l.OutQty, l.UnitCost, l.RefNo FROM t_stock_ledger l WHERE l.LedgerID = :id "
				+ "FOR UPDATE").setParameter("id", ledgerId).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Ledger entry " + ledgerId + " was not found");
		}
		Object[] l = rows.get(0);
		if (!ctx.storeId.equals(toInt(l[1]))) {
			throw StockException.forbidden("Only the store of the entry can reverse it");
		}
		if (!"ADJUSTMENT".equals(l[5])) {
			throw StockException.invalid("Only an adjustment entry can be reversed here. Use transfer cancel or camp "
					+ "return for " + l[5] + ".");
		}
		Number done = (Number) em.createNativeQuery("SELECT COUNT(*) FROM t_stock_ledger r WHERE r.RefType = 'REVERSAL' "
				+ "AND r.RefID = :id").setParameter("id", ledgerId).getSingleResult();
		if (done.intValue() > 0) {
			throw StockException.invalid("Ledger entry " + ledgerId + " is already reversed");
		}
		Integer itemId = toInt(l[2]);
		String batchNo = (String) l[3];
		Date expiry = StockSupport.toDate(l[4]);
		int in = toIntOrZero(l[6]);
		int out = toIntOrZero(l[7]);
		BigDecimal cost = l[8] == null ? null : new BigDecimal(l[8].toString());
		if (out > 0) {
			support.addStock(ctx.storeId, itemId, batchNo, expiry, out, cost, "adjustmentReversal", ledgerId, ctx.userName);
		}
		if (in > 0) {
			support.takeStock(ctx.storeId, itemId, batchNo, in, "Reversal");
		}
		support.ledger(ctx.storeId, itemId, batchNo, expiry, "ADJUSTMENT_REVERSAL", out, in, cost, "REVERSAL", ledgerId,
				(String) l[9], ctx.userName);
		Integer newId = support.lastInsertId();
		support.audit(ctx, "STOCK_LEDGER", ledgerId, "REVERSE", (out > 0 ? "out " + out : "in " + in),
				"reversed by ledger " + newId + " - " + reason);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("reversedLedgerID", ledgerId);
		m.put("ledgerID", newId);
		m.put("inQty", out);
		m.put("outQty", in);
		return m;
	}

	private void requireTable() {
		Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = "
				+ "DATABASE() AND TABLE_NAME = 't_stock_adjustment'").getSingleResult();
		if (n.intValue() == 0) {
			throw StockException.invalid("Stock adjustment needs the t_stock_adjustment table: run AMRIT-DB migration "
					+ "V165 (db/stock_adjustment.sql)");
		}
	}
}
