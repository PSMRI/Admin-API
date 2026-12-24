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

import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * National stock that was never transferred can be made inactive, and active again. An inactive batch
 * leaves usable stock: its t_itemstockentry rows are set Deleted, so transfers, indents, availability and
 * reports no longer count it. Each action is kept in t_stock_inactive (with the stock rows it switched
 * off, so the reverse restores exactly those), posted to the stock ledger (STOCK_INACTIVE out /
 * STOCK_ACTIVE in) and to the audit log.
 */
@Service
public class StockInactiveService {

	public static final String INACTIVE = "STOCK_INACTIVE";
	public static final String ACTIVE = "STOCK_ACTIVE";

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	public StockInactiveService(StockSupport support) {
		this.support = support;
	}

	/** True when this store has sent this item + batch on a transfer that is not cancelled. */
	public boolean transferred(Integer storeId, Integer itemId, String batchNo) {
		Object n = em.createNativeQuery("SELECT COUNT(*) FROM t_inventory_movement m JOIN t_inventory_movement_line l "
				+ "ON l.MovementID = m.MovementID AND (l.Deleted IS NULL OR l.Deleted = 0) WHERE m.MovementType = 'TRANSFER' "
				+ "AND m.FromFacilityID = :s AND m.Status <> 'Cancelled' AND (m.Deleted IS NULL OR m.Deleted = 0) "
				+ "AND l.ItemID = :i AND l.BatchNo = :b").setParameter("s", storeId).setParameter("i", itemId)
				.setParameter("b", batchNo).getSingleResult();
		return ((Number) n).intValue() > 0;
	}

	/** May this batch be made inactive (National, never transferred)? Used by getItemBatches. */
	public boolean canInactivate(StockContext ctx, Integer itemId, String batchNo) {
		return ctx.isLevel(StockContext.NATIONAL) && ctx.storeId != null && tableReady()
				&& !transferred(ctx.storeId, itemId, batchNo);
	}

	/** POST inventory/stockInactive/inactivate {itemID, batchNo, reason}. */
	@Transactional
	public Map<String, Object> inactivate(StockContext ctx, JsonObject body) {
		requireNational(ctx);
		requireReady();
		Integer itemId = StockSupport.integer(body, "itemID");
		String batchNo = str(body, "batchNo");
		String reason = str(body, "reason");
		if (itemId == null || batchNo == null) {
			throw StockException.invalid("itemID and batchNo are required");
		}
		if (reason == null) {
			throw StockException.invalid("Reason is required to make stock inactive");
		}
		if (reason.length() > 500) {
			throw StockException.invalid("Reason can be at most 500 characters");
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT s.ItemStockEntryID, s.QuantityInHand, s.ExpiryDate, "
				+ "s.TotalCostPrice, s.Quantity FROM t_itemstockentry s WHERE s.FacilityID = :f AND s.ItemID = :i "
				+ "AND s.BatchNo = :b AND (s.Deleted IS NULL OR s.Deleted = 0) AND s.QuantityInHand > 0 FOR UPDATE")
				.setParameter("f", ctx.storeId).setParameter("i", itemId).setParameter("b", batchNo).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Batch " + batchNo + " of this item has no stock at your store");
		}
		if (transferred(ctx.storeId, itemId, batchNo)) {
			throw StockException.invalid("Batch " + batchNo + " has already been transferred. Only stock that was "
					+ "never transferred can be made inactive");
		}
		List<Integer> ids = new ArrayList<>();
		int qty = 0;
		Date expiry = null;
		BigDecimal cost = BigDecimal.ZERO;
		long received = 0;
		for (Object[] r : rows) {
			ids.add(toInt(r[0]));
			qty += toIntOrZero(r[1]);
			Date e = StockSupport.toDate(r[2]);
			if (e != null && (expiry == null || e.before(expiry))) {
				expiry = e;
			}
			if (r[3] != null) {
				cost = cost.add(new BigDecimal(r[3].toString()));
			}
			received += toIntOrZero(r[4]);
		}
		BigDecimal unitCost = StockSupport.unitCostOf(cost, received);
		em.createNativeQuery("UPDATE t_itemstockentry SET Deleted = 1 WHERE ItemStockEntryID IN (:ids)")
				.setParameter("ids", ids).executeUpdate();
		em.createNativeQuery("INSERT INTO t_stock_inactive (FacilityID, ItemID, BatchNo, ExpiryDate, Quantity, StockEntryIDs, "
				+ "Reason, Status, InactiveBy) VALUES (:f, :i, :b, :e, :q, :ids, :r, 'Inactive', :u)")
				.setParameter("f", ctx.storeId).setParameter("i", itemId).setParameter("b", batchNo).setParameter("e", expiry)
				.setParameter("q", qty).setParameter("ids", ids.stream().map(String::valueOf).collect(Collectors.joining(",")))
				.setParameter("r", reason).setParameter("u", ctx.userName).executeUpdate();
		Integer id = support.lastInsertId();
		support.ledger(ctx.storeId, itemId, batchNo, expiry, INACTIVE, 0, qty, unitCost, INACTIVE, id, batchNo,
				ctx.userName);
		support.audit(ctx, INACTIVE, id, "INACTIVATE", null,
				"{\"itemID\":" + itemId + ",\"batchNo\":\"" + esc(batchNo) + "\",\"quantity\":" + qty + ",\"reason\":\""
						+ esc(reason) + "\"}");
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("inactiveID", id);
		res.put("itemID", itemId);
		res.put("batchNo", batchNo);
		res.put("quantity", qty);
		res.put("status", "Inactive");
		return res;
	}

	/** POST inventory/stockInactive/activate {inactiveID, reason?}: the same stock rows count again. */
	@Transactional
	public Map<String, Object> activate(StockContext ctx, JsonObject body) {
		requireNational(ctx);
		requireReady();
		Integer id = StockSupport.integer(body, "inactiveID");
		if (id == null) {
			throw StockException.invalid("inactiveID is required");
		}
		String reason = str(body, "reason");
		@SuppressWarnings("unchecked")
		List<Object[]> found = em.createNativeQuery("SELECT FacilityID, ItemID, BatchNo, ExpiryDate, StockEntryIDs, Status "
				+ "FROM t_stock_inactive WHERE InactiveID = :id FOR UPDATE").setParameter("id", id).getResultList();
		if (found.isEmpty() || !ctx.storeId.equals(toInt(found.get(0)[0]))) {
			throw StockException.invalid("Inactive stock " + id + " was not found at your store");
		}
		Object[] r = found.get(0);
		if (!"Inactive".equals(r[5])) {
			throw StockException.invalid("This stock is already active again");
		}
		List<Integer> ids = new ArrayList<>();
		for (String s : String.valueOf(r[4]).split(",")) {
			if (!s.isBlank()) {
				ids.add(Integer.valueOf(s.trim()));
			}
		}
		int qty = 0;
		BigDecimal cost = BigDecimal.ZERO;
		long received = 0;
		if (!ids.isEmpty()) {
			@SuppressWarnings("unchecked")
			List<Object[]> rows = em.createNativeQuery("SELECT QuantityInHand, TotalCostPrice, Quantity FROM t_itemstockentry "
					+ "WHERE ItemStockEntryID IN (:ids) AND FacilityID = :f FOR UPDATE").setParameter("ids", ids)
					.setParameter("f", ctx.storeId).getResultList();
			for (Object[] s : rows) {
				qty += toIntOrZero(s[0]);
				if (s[1] != null) {
					cost = cost.add(new BigDecimal(s[1].toString()));
				}
				received += toIntOrZero(s[2]);
			}
			em.createNativeQuery("UPDATE t_itemstockentry SET Deleted = 0 WHERE ItemStockEntryID IN (:ids) AND FacilityID = :f")
					.setParameter("ids", ids).setParameter("f", ctx.storeId).executeUpdate();
		}
		em.createNativeQuery("UPDATE t_stock_inactive SET Status = 'Active', ActivatedBy = :u, ActivatedDate = NOW(), "
				+ "ActivateReason = :r WHERE InactiveID = :id").setParameter("u", ctx.userName).setParameter("r", reason)
				.setParameter("id", id).executeUpdate();
		Integer itemId = toInt(r[1]);
		String batchNo = (String) r[2];
		support.ledger(ctx.storeId, itemId, batchNo, StockSupport.toDate(r[3]), ACTIVE, qty, 0,
				StockSupport.unitCostOf(cost, received), ACTIVE, id, batchNo, ctx.userName);
		support.audit(ctx, INACTIVE, id, "ACTIVATE", "Inactive",
				"{\"quantity\":" + qty + (reason == null ? "" : ",\"reason\":\"" + esc(reason) + "\"") + "}");
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("inactiveID", id);
		res.put("itemID", itemId);
		res.put("batchNo", batchNo);
		res.put("quantity", qty);
		res.put("status", "Active");
		return res;
	}

	/** POST inventory/stockInactive/list {status?: Inactive | Active | All}: the store's inactive stock, newest first. */
	@SuppressWarnings("unchecked")
	@Transactional(readOnly = true)
	public List<Map<String, Object>> list(StockContext ctx, JsonObject body) {
		requireNational(ctx);
		List<Map<String, Object>> out = new ArrayList<>();
		if (!tableReady()) {
			return out;
		}
		String status = str(body, "status");
		boolean all = "All".equalsIgnoreCase(status);
		String wanted = "Active".equalsIgnoreCase(status) ? "Active" : "Inactive";
		List<Object[]> rows;
		jakarta.persistence.Query q = em.createNativeQuery("SELECT x.InactiveID, x.ItemID, TRIM(i.ItemName), i.IsMedical, x.BatchNo, "
				+ "x.ExpiryDate, x.Quantity, x.Reason, x.Status, x.InactiveBy, x.InactiveDate, x.ActivatedBy, x.ActivatedDate, "
				+ "x.ActivateReason FROM t_stock_inactive x LEFT JOIN m_item i ON i.ItemID = x.ItemID WHERE x.FacilityID = :f"
				+ (all ? "" : " AND x.Status = :st") + " ORDER BY x.InactiveID DESC");
		q.setParameter("f", ctx.storeId);
		if (!all) {
			q.setParameter("st", wanted);
		}
		rows = q.getResultList();
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("inactiveID", toInt(r[0]));
			m.put("itemID", toInt(r[1]));
			m.put("itemName", r[2]);
			m.put("itemClass", r[3] == null ? null : (Boolean.TRUE.equals(StockSupport.toBool(r[3])) ? "Medicines" : "Consumables"));
			m.put("batchNo", r[4]);
			m.put("expiryDate", StockSupport.dateStr(r[5]));
			m.put("quantity", toIntOrZero(r[6]));
			m.put("reason", r[7]);
			m.put("status", r[8]);
			m.put("inactiveBy", r[9]);
			m.put("inactiveDate", StockSupport.timestampStr(r[10]));
			m.put("activatedBy", r[11]);
			m.put("activatedDate", StockSupport.timestampStr(r[12]));
			m.put("activateReason", r[13]);
			out.add(m);
		}
		return out;
	}

	private static void requireNational(StockContext ctx) {
		if (ctx.storeId == null || !ctx.isLevel(StockContext.NATIONAL)) {
			throw StockException.forbidden("Only National can make stock inactive or active again");
		}
	}

	private void requireReady() {
		if (!tableReady()) {
			throw StockException.invalid("Inactive stock needs the t_stock_inactive table: run the AMRIT-DB migration "
					+ "(V183__Inventory_Stock_Inactive.sql)");
		}
	}

	private Boolean ready;

	private boolean tableReady() {
		if (!Boolean.TRUE.equals(ready)) {
			Object n = em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
					+ "AND TABLE_NAME = 't_stock_inactive'").getSingleResult();
			ready = ((Number) n).intValue() > 0;
		}
		return ready;
	}

	private static String str(JsonObject body, String key) {
		if (body == null || !body.has(key) || body.get(key).isJsonNull()) {
			return null;
		}
		String s = body.get(key).getAsString().trim();
		return s.isEmpty() ? null : s;
	}

	private static String esc(String s) {
		return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
	}
}
