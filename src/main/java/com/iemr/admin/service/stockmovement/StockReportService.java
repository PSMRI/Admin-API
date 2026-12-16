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
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * S9.4: reports built from t_stock_ledger (stock ledger, opening and closing, forecasting) and
 * the ledger entry of a stock invoice. S9.1: a report is for the caller's store or a store below
 * it. S9.2: unit cost only for price roles.
 */
@Service
public class StockReportService {

	/** Movement types that bring stock in for a reason other than a return. */
	private static final String RECEIVED = "'STOCK_ENTRY','RECEIPT_IN','LOCAL_PURCHASE','PHYSICAL_STOCK_ENTRY'";
	/** Stock coming back: camp returns and cancelled transfers. */
	private static final String RETURNED = "'CAMP_RETURN','TRANSFER_CANCEL'";
	/** Stock going out of the store to a lower store or a camp. */
	private static final String ISSUED = "'TRANSFER_OUT','CAMP_ISSUE','PATIENT_ISSUE'";

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	public StockReportService(StockSupport support) {
		this.support = support;
	}

	/** The store a report is for: the one asked (own location and below) or the caller's own. */
	public Integer reportStore(StockContext ctx, Integer facilityId) {
		if (facilityId == null) {
			if (!ctx.hasStore()) {
				throw StockException.invalid("facilityID is mandatory for a user without a store");
			}
			return ctx.storeId;
		}
		support.requireVisible(ctx, facilityId, "Store " + facilityId);
		return facilityId;
	}

	/* ------------------------------ stock ledger ------------------------------ */

	/** Ledger lines of a store with a running balance per item, oldest first. */
	@Transactional(readOnly = true)
	public Map<String, Object> stockLedger(StockContext ctx, Integer facilityId, Integer itemId, Date from, Date to,
			int pageNo, int pageSize) {
		Integer store = reportStore(ctx, facilityId);
		Map<Integer, Integer> balance = new HashMap<>();
		if (from != null) {
			Query o = em.createNativeQuery("SELECT l.ItemID, SUM(l.InQty) - SUM(l.OutQty) FROM t_stock_ledger l "
					+ "WHERE l.FacilityID = :f AND l.CreatedDate < :from" + (itemId == null ? "" : " AND l.ItemID = :i")
					+ " GROUP BY l.ItemID").setParameter("f", store).setParameter("from", from);
			if (itemId != null) {
				o.setParameter("i", itemId);
			}
			for (Object r : o.getResultList()) {
				Object[] row = (Object[]) r;
				balance.put(toInt(row[0]), toIntOrZero(row[1]));
			}
		}
		StringBuilder sql = new StringBuilder("SELECT l.LedgerID, l.CreatedDate, l.ItemID, TRIM(i.ItemName), l.BatchNo, "
				+ "l.ExpiryDate, l.MovementType, l.InQty, l.OutQty, l.UnitCost, l.RefType, l.RefID, l.RefNo, l.CreatedBy "
				+ "FROM t_stock_ledger l LEFT JOIN m_item i ON i.ItemID = l.ItemID WHERE l.FacilityID = :f");
		if (itemId != null) {
			sql.append(" AND l.ItemID = :i");
		}
		if (from != null) {
			sql.append(" AND l.CreatedDate >= :from");
		}
		if (to != null) {
			sql.append(" AND l.CreatedDate < DATE_ADD(:to, INTERVAL 1 DAY)");
		}
		sql.append(" ORDER BY l.CreatedDate, l.LedgerID");
		Query q = em.createNativeQuery(sql.toString()).setParameter("f", store);
		if (itemId != null) {
			q.setParameter("i", itemId);
		}
		if (from != null) {
			q.setParameter("from", from);
		}
		if (to != null) {
			q.setParameter("to", to);
		}
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Integer item = toInt(l[2]);
			int in = toIntOrZero(l[7]);
			int out = toIntOrZero(l[8]);
			int bal = balance.getOrDefault(item, 0) + in - out;
			balance.put(item, bal);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("ledgerID", toInt(l[0]));
			m.put("date", StockSupport.timestampStr(l[1]));
			m.put("itemID", item);
			m.put("itemName", l[3]);
			m.put("batchNo", l[4]);
			m.put("expiryDate", StockSupport.dateStr(l[5]));
			m.put("movementType", l[6]);
			m.put("inQty", in);
			m.put("outQty", out);
			m.put("balance", bal);
			if (ctx.canViewPrice) {
				m.put("unitCost", StockSupport.money(l[9]));
			}
			m.put("refType", l[10]);
			m.put("refID", toInt(l[11]));
			m.put("refNo", l[12]);
			m.put("createdBy", l[13]);
			rows.add(m);
		}
		// newest first for the screen; the balance was worked out oldest first
		java.util.Collections.reverse(rows);
		return page(store, rows, pageNo, pageSize);
	}

	/* ------------------------------ opening and closing ------------------------------ */

	/** Per item for a month: opening, received, returned, issued, adjusted (net) and closing. */
	@Transactional(readOnly = true)
	public Map<String, Object> openingClosing(StockContext ctx, Integer facilityId, String month, String itemClass) {
		Integer store = reportStore(ctx, facilityId);
		YearMonth ym;
		try {
			ym = month == null || month.isBlank() ? YearMonth.now() : YearMonth.parse(month.trim());
		} catch (RuntimeException e) {
			throw StockException.invalid("month must be yyyy-MM");
		}
		Date start = Date.valueOf(ym.atDay(1));
		Date end = Date.valueOf(ym.plusMonths(1).atDay(1));
		String cls = itemClass == null ? null : StockSupport.normalizeItemClass(itemClass);
		Query q = em.createNativeQuery("SELECT l.ItemID, TRIM(i.ItemName), i.IsMedical, "
				+ "SUM(CASE WHEN l.CreatedDate < :s THEN l.InQty - l.OutQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType IN (" + RECEIVED + ") THEN l.InQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType IN (" + RETURNED + ") THEN l.InQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType IN (" + ISSUED + ") THEN l.OutQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType NOT IN (" + RECEIVED + "," + RETURNED + ","
				+ ISSUED + ") THEN l.InQty - l.OutQty ELSE 0 END) "
				+ "FROM t_stock_ledger l LEFT JOIN m_item i ON i.ItemID = l.ItemID "
				+ "WHERE l.FacilityID = :f AND l.CreatedDate < :e"
				+ (cls == null ? "" : StockSupport.isMedicines(cls) ? " AND i.IsMedical = 1"
						: " AND (i.IsMedical IS NULL OR i.IsMedical = 0)")
				+ " GROUP BY l.ItemID, i.ItemName, i.IsMedical ORDER BY TRIM(i.ItemName)").setParameter("s", start)
				.setParameter("e", end).setParameter("f", store);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			int opening = toIntOrZero(l[3]);
			int received = toIntOrZero(l[4]);
			int returned = toIntOrZero(l[5]);
			int issued = toIntOrZero(l[6]);
			int adjusted = toIntOrZero(l[7]);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("itemID", toInt(l[0]));
			m.put("itemName", l[1]);
			m.put("itemClass", Boolean.TRUE.equals(StockSupport.toBool(l[2])) ? "Medicines" : "Consumables");
			m.put("opening", opening);
			m.put("received", received);
			m.put("returned", returned);
			m.put("issued", issued);
			m.put("adjusted", adjusted);
			m.put("closing", opening + received + returned - issued + adjusted);
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", store);
		res.put("month", ym.toString());
		res.put("rows", rows);
		return res;
	}

	/* ------------------------------ forecasting ------------------------------ */

	/**
	 * Average monthly consumption over the last full months (issued - returned), current stock
	 * from the ledger, months of stock left and the quantity needed to cover coverMonths.
	 */
	@Transactional(readOnly = true)
	public Map<String, Object> forecast(StockContext ctx, Integer facilityId, Integer months, Integer coverMonths) {
		Integer store = reportStore(ctx, facilityId);
		int n = months == null ? 3 : Math.max(1, Math.min(24, months));
		int cover = coverMonths == null ? 3 : Math.max(1, Math.min(24, coverMonths));
		LocalDate thisMonth = LocalDate.now().withDayOfMonth(1);
		Date from = Date.valueOf(thisMonth.minusMonths(n));
		Date to = Date.valueOf(thisMonth);
		Query q = em.createNativeQuery("SELECT l.ItemID, TRIM(i.ItemName), i.IsMedical, SUM(l.InQty) - SUM(l.OutQty), "
				+ "SUM(CASE WHEN l.CreatedDate >= :from AND l.CreatedDate < :to AND l.MovementType IN (" + ISSUED
				+ ") THEN l.OutQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.CreatedDate >= :from AND l.CreatedDate < :to AND l.MovementType IN (" + RETURNED
				+ ") THEN l.InQty ELSE 0 END) "
				+ "FROM t_stock_ledger l LEFT JOIN m_item i ON i.ItemID = l.ItemID WHERE l.FacilityID = :f "
				+ "GROUP BY l.ItemID, i.ItemName, i.IsMedical ORDER BY TRIM(i.ItemName)").setParameter("from", from)
				.setParameter("to", to).setParameter("f", store);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			int stock = toIntOrZero(l[3]);
			int consumed = Math.max(0, toIntOrZero(l[4]) - toIntOrZero(l[5]));
			BigDecimal avg = BigDecimal.valueOf(consumed).divide(BigDecimal.valueOf(n), 1, RoundingMode.HALF_UP);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("itemID", toInt(l[0]));
			m.put("itemName", l[1]);
			m.put("itemClass", Boolean.TRUE.equals(StockSupport.toBool(l[2])) ? "Medicines" : "Consumables");
			m.put("currentStock", stock);
			m.put("consumedInPeriod", consumed);
			m.put("avgMonthlyConsumption", avg);
			m.put("monthsOfStock", avg.signum() == 0 ? null
					: BigDecimal.valueOf(stock).divide(avg, 1, RoundingMode.HALF_UP));
			m.put("requiredQty", Math.max(0, avg.multiply(BigDecimal.valueOf(cover)).setScale(0, RoundingMode.CEILING)
					.intValue() - stock));
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", store);
		res.put("periodFrom", from.toString());
		res.put("periodTo", Date.valueOf(thisMonth.minusDays(1)).toString());
		res.put("months", n);
		res.put("coverMonths", cover);
		res.put("rows", rows);
		return res;
	}

	/* ------------------------------ threshold ------------------------------ */

	/** Items of a store at or below their threshold (m_itemfacilitymapping.ThresholdLevel) or out of stock. */
	@Transactional(readOnly = true)
	public Map<String, Object> threshold(StockContext ctx, Integer facilityId) {
		Integer store = reportStore(ctx, facilityId);
		Query q = em.createNativeQuery("SELECT m.ItemID, TRIM(i.ItemName), MAX(m.ThresholdLevel), "
				+ "(SELECT COALESCE(SUM(s.QuantityInHand), 0) FROM t_itemstockentry s WHERE s.FacilityID = :f "
				+ "  AND s.ItemID = m.ItemID AND (s.Deleted IS NULL OR s.Deleted = 0) "
				+ "  AND (s.ExpiryDate IS NULL OR s.ExpiryDate >= CURDATE())) "
				+ "FROM m_itemfacilitymapping m JOIN m_item i ON i.ItemID = m.ItemID "
				+ "WHERE m.FacilityID = :f AND (m.Deleted IS NULL OR m.Deleted = 0) "
				+ "GROUP BY m.ItemID, i.ItemName ORDER BY TRIM(i.ItemName)").setParameter("f", store);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Integer threshold = toInt(l[2]);
			int stock = toIntOrZero(l[3]);
			if (stock > 0 && (threshold == null || stock > threshold)) {
				continue;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("itemID", toInt(l[0]));
			m.put("itemName", l[1]);
			m.put("currentStock", stock);
			m.put("thresholdLevel", threshold);
			m.put("status", stock == 0 ? "OutOfStock" : "BelowThreshold");
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", store);
		res.put("rows", rows);
		return res;
	}

	/* ------------------------------ stock invoice ledger ------------------------------ */

	/** S9.4: ledger entries (STOCK_ENTRY) of a stock invoice saved by /stockEntry/saveInvoice. */
	@Transactional
	public int postStockInvoice(Integer stockInvoiceId, Integer facilityId, String user) {
		support.audit("STOCK_ENTRY", stockInvoiceId, "SAVE", null, "Stock invoice " + stockInvoiceId, user);
		return em.createNativeQuery("INSERT INTO t_stock_ledger (FacilityID, ItemID, BatchNo, ExpiryDate, MovementType, "
				+ "InQty, OutQty, UnitCost, RefType, RefID, RefNo, CreatedBy) SELECT :f, l.ItemID, l.BatchNo, "
				+ "l.ExpiryDate, 'STOCK_ENTRY', l.Quantity, 0, l.PerItemCost, 'STOCK_ENTRY', l.StockInvoiceID, "
				+ "LEFT(COALESCE(si.StockEntryNo, si.InvoiceNumber), 50), :u FROM t_stock_invoice_line l "
				+ "JOIN t_stock_invoice si ON si.StockInvoiceID = l.StockInvoiceID "
				+ "WHERE l.StockInvoiceID = :id AND l.Deleted = 0").setParameter("f", facilityId)
				.setParameter("u", user).setParameter("id", stockInvoiceId).executeUpdate();
	}

	/**
	 * STOP-697: ledger entries (PHYSICAL_STOCK_ENTRY, stock in) of a physical stock entry saved by
	 * /physicalStockEntry: one per stock row it added. Same transaction as the stock rows.
	 */
	@Transactional
	public int postPhysicalStockEntry(Integer phyEntryId, String refNo, String user) {
		return em.createNativeQuery("INSERT INTO t_stock_ledger (FacilityID, ItemID, BatchNo, ExpiryDate, MovementType, "
				+ "InQty, OutQty, UnitCost, RefType, RefID, RefNo, CreatedBy) SELECT e.FacilityID, e.ItemID, e.BatchNo, "
				+ "e.ExpiryDate, 'PHYSICAL_STOCK_ENTRY', e.Quantity, 0, "
				+ "CASE WHEN e.Quantity > 0 AND e.TotalCostPrice IS NOT NULL THEN ROUND(e.TotalCostPrice / e.Quantity, 2) END, "
				+ "'PHYSICAL_STOCK_ENTRY', e.EntryTypeID, LEFT(COALESCE(:ref, CONCAT('PHY-', e.EntryTypeID)), 50), "
				+ "LEFT(COALESCE(:u, e.CreatedBy, 'system'), 100) FROM t_itemstockentry e "
				+ "WHERE e.EntryType = 'physicalStockEntry' AND e.EntryTypeID = :id AND e.Quantity > 0 "
				+ "AND (e.Deleted IS NULL OR e.Deleted = 0)")
				.setParameter("ref", refNo).setParameter("u", user).setParameter("id", phyEntryId).executeUpdate();
	}

	/**
	 * STOP-697: ledger entries (stock out) of the stock exits of an issue, e.g. a patient issue saved by
	 * /stockExit: one per batch the issue took stock from. Same transaction as the stock update.
	 */
	@Transactional
	public int postStockExit(String movementType, String exitType, Integer exitTypeId, String user) {
		return em.createNativeQuery("INSERT INTO t_stock_ledger (FacilityID, ItemID, BatchNo, ExpiryDate, MovementType, "
				+ "InQty, OutQty, UnitCost, RefType, RefID, RefNo, CreatedBy) SELECT e.FacilityID, e.ItemID, e.BatchNo, "
				+ "e.ExpiryDate, :t, 0, x.Quantity, "
				+ "CASE WHEN e.Quantity > 0 AND e.TotalCostPrice IS NOT NULL THEN ROUND(e.TotalCostPrice / e.Quantity, 2) END, "
				+ ":t, x.ExitTypeID, LEFT(CONCAT(x.ExitType, '-', x.ExitTypeID), 50), "
				+ "LEFT(COALESCE(:u, x.CreatedBy, 'system'), 100) FROM t_itemstockexit x "
				+ "JOIN t_itemstockentry e ON e.ItemStockEntryID = x.ItemStockEntryID "
				+ "WHERE x.ExitType = :xt AND x.ExitTypeID = :id AND x.Quantity > 0 AND (x.Deleted IS NULL OR x.Deleted = 0)")
				.setParameter("t", movementType).setParameter("xt", exitType).setParameter("u", user)
				.setParameter("id", exitTypeId).executeUpdate();
	}

	private static Map<String, Object> page(Integer store, List<Map<String, Object>> rows, int pageNo, int pageSize) {
		int from = Math.min(rows.size(), (pageNo - 1) * pageSize);
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", store);
		res.put("pageNo", pageNo);
		res.put("pageSize", pageSize);
		res.put("totalRecords", rows.size());
		res.put("rows", rows.subList(from, Math.min(rows.size(), from + pageSize)));
		return res;
	}
}
