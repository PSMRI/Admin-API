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
package com.iemr.admin.service.inventoryreport;

import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iemr.admin.service.indent.IndentAccess;
import com.iemr.admin.service.inventoryaudit.InventoryAuditService;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * E10 Reports (STOP-698 .. STOP-706). Every report covers the caller's own stores and everything
 * below (S9.1), exports to Excel and PDF (ReportTable) and shows price columns only to National
 * roles (S9.2). Stock figures come from the stock ledger (S9.4) unless said otherwise.
 */
@Service
public class InventoryReportsService {

	public static final List<String> REPORTS = List.of("openingClosing", "dailyOpeningClosing", "consumption", "forecast", "threshold",
			"nearExpiry", "transferRegister", "pendingReceipts", "discrepancy", "localPurchase", "stockLedger",
			"assetRegister", "warrantyExpiry", "userList", "bulkUploadLog");

	private static final int MAX_ROWS = 50000;

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;
	private final InventoryAuditService audit;

	@Value("${inventory.indent.service-line:Inventory}")
	private String inventoryServiceLine;

	/** Resolves the store of a Provider Admin (admin level + location), as the stock screens do. */
	@Autowired(required = false)
	private IndentAccess indentAccess;

	public InventoryReportsService(StockSupport support, InventoryAuditService audit) {
		this.support = support;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public ReportTable build(String report, StockContext ctx, Map<String, String> f) {
		ReportTable t;
		switch (report) {
		case "openingClosing":
			t = openingClosing(ctx, f);
			break;
		case "dailyOpeningClosing":
			t = dailyOpeningClosing(ctx, f);
			break;
		case "consumption":
			t = consumption(ctx, f);
			break;
		case "forecast":
			t = forecast(ctx, f, false);
			break;
		case "threshold":
			t = forecast(ctx, f, true);
			break;
		case "nearExpiry":
			t = nearExpiry(ctx, f);
			break;
		case "transferRegister":
			t = transfers(ctx, f, false);
			break;
		case "pendingReceipts":
			t = transfers(ctx, f, true);
			break;
		case "discrepancy":
			t = discrepancy(ctx, f);
			break;
		case "localPurchase":
			t = localPurchase(ctx, f);
			break;
		case "stockLedger":
			t = stockLedger(ctx, f);
			break;
		case "assetRegister":
			t = assets(ctx, f, false);
			break;
		case "warrantyExpiry":
			t = assets(ctx, f, true);
			break;
		case "userList":
			t = userList(ctx, f);
			break;
		case "bulkUploadLog":
			t = bulkUploadLog(ctx, f);
			break;
		default:
			throw StockException.invalid("Unknown report " + report + ". Reports: " + String.join(", ", REPORTS));
		}
		return t.applyPrice(ctx.canViewPrice);
	}

	/* ================================================================== */
	/* Scope: the caller's stores and everything below                     */
	/* ================================================================== */

	/** Store of the scope: name, level and location names. */
	static final class Store {
		Integer id;
		String name;
		String level;
		Integer stateId;
		Integer districtId;
		Integer blockId;
		String state;
		String district;
		String block;
	}

	/**
	 * Stores the report covers: the caller's location and below, narrowed by level, stateID,
	 * districtID, blockID and facilityID. Camps and other non-store facilities are left out.
	 */
	Map<Integer, Store> scope(StockContext ctx, Map<String, String> f) {
		StringBuilder sql = new StringBuilder("SELECT f.FacilityID, f.FacilityName, t.FacilityTypeName, f.StateID, "
				+ "f.DistrictID, f.BlockID, s.StateName, d.DistrictName, b.BlockName, f.StoreType FROM m_facility f "
				+ "LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID "
				+ "LEFT JOIN m_state s ON s.StateID = f.StateID LEFT JOIN m_district d ON d.DistrictID = f.DistrictID "
				+ "LEFT JOIN m_districtblock b ON b.BlockID = f.BlockID WHERE (f.Deleted IS NULL OR f.Deleted = 0)");
		Map<String, Object> p = new HashMap<>();
		if (!(ctx.globalViewer || ctx.isLevel(StockContext.NATIONAL))) {
			if (!ctx.hasStore()) {
				throw StockException.forbidden("No Inventory store is mapped to you");
			}
			if (ctx.isLevel(StockContext.STATE)) {
				sql.append(" AND f.StateID = :cs");
				p.put("cs", ctx.stateId);
			} else if (ctx.isLevel(StockContext.DISTRICT)) {
				sql.append(" AND f.DistrictID = :cd");
				p.put("cd", ctx.districtId);
			} else {
				sql.append(" AND f.FacilityID = :cf");
				p.put("cf", ctx.storeId);
			}
		}
		for (String[] k : new String[][] { { "stateID", "f.StateID" }, { "districtID", "f.DistrictID" },
				{ "blockID", "f.BlockID" }, { "facilityID", "f.FacilityID" } }) {
			Integer v = intParam(f, k[0]);
			if (v != null) {
				sql.append(" AND ").append(k[1]).append(" = :").append(k[0]);
				p.put(k[0], v);
			}
		}
		Query q = em.createNativeQuery(sql.toString());
		p.forEach(q::setParameter);
		String wantLevel = level(f.get("level"));
		Map<Integer, Store> out = new LinkedHashMap<>();
		for (Object r : q.getResultList()) {
			Object[] row = (Object[]) r;
			String type = (String) row[2];
			String level = StockSupport.levelFromTypeName(type);
			if (level == null && (row[9] != null || (type != null && type.toLowerCase(Locale.ROOT).contains("store")))) {
				level = StockSupport.levelOf(toInt(row[3]), toInt(row[4]), toInt(row[5]));
			}
			if (level == null || (wantLevel != null && !wantLevel.equals(level))) {
				continue;
			}
			Store s = new Store();
			s.id = toInt(row[0]);
			s.name = (String) row[1];
			s.level = level;
			s.stateId = toInt(row[3]);
			s.districtId = toInt(row[4]);
			s.blockId = toInt(row[5]);
			s.state = (String) row[6];
			s.district = (String) row[7];
			s.block = (String) row[8];
			out.put(s.id, s);
		}
		Integer facilityId = intParam(f, "facilityID");
		if (facilityId != null && out.isEmpty()) {
			throw StockException.forbidden("Store " + facilityId + " is outside your location or is not a store");
		}
		return out;
	}

	private static void putStore(Map<String, Object> m, Store s) {
		m.put("state", s == null ? null : s.state);
		m.put("district", s == null ? null : s.district);
		m.put("block", s == null ? null : s.block);
		m.put("storeID", s == null ? null : s.id);
		m.put("store", s == null ? null : s.name);
		m.put("level", s == null ? null : s.level);
	}

	private static ReportTable storeCols(ReportTable t) {
		return t.col("state", "State", 12).col("district", "District", 12).col("block", "Block / TU", 12)
				.col("store", "Store", 20).col("level", "Level", 8);
	}

	/* ================================================================== */
	/* S10.1 Monthly Opening & Closing Balance (STOP-698)                   */
	/* ================================================================== */

	ReportTable openingClosing(StockContext ctx, Map<String, String> f) {
		YearMonth ym;
		try {
			ym = blank(f.get("month")) ? YearMonth.now() : YearMonth.parse(f.get("month").trim());
		} catch (RuntimeException e) {
			throw StockException.invalid("month must be yyyy-MM");
		}
		ReportTable t = new ReportTable("openingClosing", "Monthly Opening & Closing Balance");
		t.filters.put("month", ym.toString());
		storeCols(t).col("itemCode", "Item Code", 10).col("itemName", "Item", 22).col("itemClass", "Class", 10)
				.col("opening", "Opening", 8).col("openingBalance", "Opening Balance Entry", 8)
				.col("received", "Received", 8).col("localPurchase", "Local Purchase", 8)
				.col("transferredOut", "Transferred Out", 8).col("issuedToCamps", "Issued to Camps", 8)
				.col("damagedExpired", "Damaged / Expired", 8).col("madeInactive", "Made Inactive", 8)
				.col("closing", "Closing", 8);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Date s = Date.valueOf(ym.atDay(1));
		Date e = Date.valueOf(ym.plusMonths(1).atDay(1));
		String in = "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType = '%s' THEN l.InQty ELSE 0 END)";
		String out = "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType = '%s' THEN l.OutQty ELSE 0 END)";
		Query q = em.createNativeQuery("SELECT l.FacilityID, l.ItemID, TRIM(i.ItemCode), TRIM(i.ItemName), i.IsMedical, "
				+ "SUM(CASE WHEN l.CreatedDate < :s THEN l.InQty - l.OutQty ELSE 0 END), "
				+ String.format(in, "STOCK_ENTRY") + " + " + String.format(in, "RECEIPT_IN") + " + "
				+ String.format(in, "PHYSICAL_STOCK_ENTRY") + ", "
				+ String.format(in, "LOCAL_PURCHASE") + ", "
				+ String.format(out, "TRANSFER_OUT") + " - " + String.format(in, "TRANSFER_CANCEL") + ", "
				+ String.format(out, "CAMP_ISSUE") + " - " + String.format(in, "CAMP_RETURN") + ", "
				+ String.format(out, "ADJUSTMENT") + " - " + String.format(in, "ADJUSTMENT_REVERSAL") + ", "
				+ "SUM(CASE WHEN l.CreatedDate >= :s THEN l.InQty - l.OutQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.CreatedDate >= :s AND l.MovementType IN (" + OPENING_TYPES + ") THEN l.InQty - l.OutQty "
				+ "ELSE 0 END), "
				// national stock made inactive, net of what was made active again
				+ String.format(out, "STOCK_INACTIVE") + " - " + String.format(in, "STOCK_ACTIVE") + " "
				+ "FROM t_stock_ledger l JOIN m_item i ON i.ItemID = l.ItemID "
				+ "WHERE l.FacilityID IN (:stores) AND l.CreatedDate < :e" + itemClassSql(f, "i")
				+ " GROUP BY l.FacilityID, l.ItemID, i.ItemCode, i.ItemName, i.IsMedical")
				.setParameter("s", s).setParameter("e", e).setParameter("stores", stores.keySet());
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(toInt(l[0])));
			m.put("itemID", toInt(l[1]));
			m.put("itemCode", l[2]);
			m.put("itemName", l[3]);
			m.put("itemClass", cls(l[4]));
			int opening = toIntOrZero(l[5]);
			m.put("opening", opening);
			m.put("openingBalance", toIntOrZero(l[12]));
			m.put("received", toIntOrZero(l[6]));
			m.put("localPurchase", toIntOrZero(l[7]));
			m.put("transferredOut", toIntOrZero(l[8]));
			m.put("issuedToCamps", toIntOrZero(l[9]));
			m.put("damagedExpired", toIntOrZero(l[10]));
			m.put("madeInactive", toIntOrZero(l[13]));
			m.put("closing", opening + toIntOrZero(l[11]));
			t.rows.add(m);
		}
		sortRows(t, "store", "itemName");
		return t;
	}

	/** STOP-681: stock entered as opening balance at go-live, and its corrections. */
	private static final String OPENING_TYPES = "'OPENING_BALANCE','OPENING_ADJUST'";

	/** Days the daily report covers at most. */
	private static final int DAILY_MAX_DAYS = 31;

	/**
	 * STOP-681 (Jira answer "every day we have to show opening and closing balance, every level"):
	 * per day, store and item, the opening balance of the day (closing of the day before), the stock
	 * entered as opening balance, the rest of the stock in and out, and the closing balance, from the
	 * stock ledger. fromDate / toDate (default today), at most 31 days.
	 */
	ReportTable dailyOpeningClosing(StockContext ctx, Map<String, String> f) {
		Date from = dateParam(f, "fromDate");
		Date to = dateParam(f, "toDate");
		LocalDate first = from == null ? (to == null ? LocalDate.now() : to.toLocalDate()) : from.toLocalDate();
		LocalDate last = to == null ? first : to.toLocalDate();
		if (last.isBefore(first)) {
			throw StockException.invalid("toDate cannot be before fromDate");
		}
		if (java.time.temporal.ChronoUnit.DAYS.between(first, last) >= DAILY_MAX_DAYS) {
			throw StockException.invalid("The daily report covers at most " + DAILY_MAX_DAYS + " days");
		}
		ReportTable t = new ReportTable("dailyOpeningClosing", "Daily Opening & Closing Balance");
		t.filters.put("fromDate", Date.valueOf(first));
		t.filters.put("toDate", Date.valueOf(last));
		t.col("date", "Date", 10);
		storeCols(t).col("itemCode", "Item Code", 10).col("itemName", "Item", 22).col("itemClass", "Class", 10)
				.col("opening", "Opening", 8).col("openingBalance", "Opening Balance Entry", 8)
				.col("stockIn", "Stock In", 8).col("stockOut", "Stock Out", 8).col("closing", "Closing", 8);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Date s = Date.valueOf(first);
		Date e = Date.valueOf(last.plusDays(1));
		Map<String, Object[]> items = new LinkedHashMap<>();
		Map<String, Integer> balance = new HashMap<>();
		Query o = em.createNativeQuery("SELECT l.FacilityID, l.ItemID, TRIM(i.ItemCode), TRIM(i.ItemName), i.IsMedical, "
				+ "SUM(l.InQty) - SUM(l.OutQty) FROM t_stock_ledger l JOIN m_item i ON i.ItemID = l.ItemID "
				+ "WHERE l.FacilityID IN (:stores) AND l.CreatedDate < :s" + itemClassSql(f, "i")
				+ " GROUP BY l.FacilityID, l.ItemID, i.ItemCode, i.ItemName, i.IsMedical")
				.setParameter("stores", stores.keySet()).setParameter("s", s);
		for (Object r : o.getResultList()) {
			Object[] l = (Object[]) r;
			String key = toInt(l[0]) + "|" + toInt(l[1]);
			items.put(key, l);
			balance.put(key, toIntOrZero(l[5]));
		}
		Map<String, int[]> moves = new HashMap<>();
		Query q = em.createNativeQuery("SELECT l.FacilityID, l.ItemID, TRIM(i.ItemCode), TRIM(i.ItemName), i.IsMedical, "
				+ "DATE(l.CreatedDate), "
				+ "SUM(CASE WHEN l.MovementType IN (" + OPENING_TYPES + ") THEN l.InQty - l.OutQty ELSE 0 END), "
				+ "SUM(CASE WHEN l.MovementType IN (" + OPENING_TYPES + ") THEN 0 ELSE l.InQty END), "
				+ "SUM(CASE WHEN l.MovementType IN (" + OPENING_TYPES + ") THEN 0 ELSE l.OutQty END) "
				+ "FROM t_stock_ledger l JOIN m_item i ON i.ItemID = l.ItemID "
				+ "WHERE l.FacilityID IN (:stores) AND l.CreatedDate >= :s AND l.CreatedDate < :e" + itemClassSql(f, "i")
				+ " GROUP BY l.FacilityID, l.ItemID, i.ItemCode, i.ItemName, i.IsMedical, DATE(l.CreatedDate)")
				.setParameter("stores", stores.keySet()).setParameter("s", s).setParameter("e", e);
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			String key = toInt(l[0]) + "|" + toInt(l[1]);
			items.putIfAbsent(key, l);
			moves.put(key + "|" + StockSupport.dateStr(l[5]), new int[] { toIntOrZero(l[6]), toIntOrZero(l[7]),
					toIntOrZero(l[8]) });
		}
		List<Map<String, Object>> rows = new ArrayList<>();
		for (LocalDate d = first; !d.isAfter(last) && rows.size() < MAX_ROWS; d = d.plusDays(1)) {
			String day = d.toString();
			for (Map.Entry<String, Object[]> it : items.entrySet()) {
				String key = it.getKey();
				Object[] l = it.getValue();
				int opening = balance.getOrDefault(key, 0);
				int[] mv = moves.getOrDefault(key + "|" + day, new int[3]);
				int closing = opening + mv[0] + mv[1] - mv[2];
				balance.put(key, closing);
				if (opening == 0 && mv[0] == 0 && mv[1] == 0 && mv[2] == 0) {
					continue;
				}
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("date", day);
				putStore(m, stores.get(toInt(l[0])));
				m.put("itemID", toInt(l[1]));
				m.put("itemCode", l[2]);
				m.put("itemName", l[3]);
				m.put("itemClass", cls(l[4]));
				m.put("opening", opening);
				m.put("openingBalance", mv[0]);
				m.put("stockIn", mv[1]);
				m.put("stockOut", mv[2]);
				m.put("closing", closing);
				rows.add(m);
			}
		}
		rows.sort(java.util.Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("date")))
				.thenComparing(m -> String.valueOf(m.get("store")))
				.thenComparing(m -> String.valueOf(m.get("itemName"))));
		t.rows.addAll(rows);
		return t;
	}

	/* ================================================================== */
	/* S10.2 Consumption Report (STOP-699)                                 */
	/* ================================================================== */

	ReportTable consumption(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("consumption", "Consumption Report");
		storeCols(t).col("camp", "Camp", 18).col("month", "Month", 8).col("itemName", "Item", 22)
				.col("issued", "Issued", 8).col("returned", "Returned", 8).col("consumed", "Consumed", 8)
				.col("personsScreened", "Persons Screened", 8).col("usagePerPerson", "Usage / Person", 8)
				.price("consumedValue", "Consumed Value", 10);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Date from = dateParam(f, "fromDate");
		Date to = dateParam(f, "toDate");
		Integer itemId = intParam(f, "itemID");
		Integer campId = intParam(f, "campID");
		t.filters.put("fromDate", from);
		t.filters.put("toDate", to);
		String where = " AND ci.FacilityID IN (:stores)" + (from == null ? "" : " AND ci.IssueDate >= :from")
				+ (to == null ? "" : " AND ci.IssueDate <= :to") + (campId == null ? "" : " AND ci.CampID = :camp");
		Query q = em.createNativeQuery("SELECT ci.FacilityID, ci.CampID, cf.FacilityName, DATE_FORMAT(ci.IssueDate, '%Y-%m'), "
				+ "l.ItemID, TRIM(i.ItemName), SUM(l.OutQty), SUM(l.InQty), SUM((l.OutQty - l.InQty) * COALESCE(l.UnitCost, 0)) "
				+ "FROM t_stock_ledger l JOIN t_camp_issue ci ON ci.CampIssueID = l.RefID "
				+ "JOIN m_item i ON i.ItemID = l.ItemID LEFT JOIN m_facility cf ON cf.FacilityID = ci.CampID "
				+ "WHERE l.RefType = 'CAMP_ISSUE' AND l.MovementType IN ('CAMP_ISSUE', 'CAMP_RETURN') "
				+ "AND (ci.Deleted IS NULL OR ci.Deleted = 0)" + where + (itemId == null ? "" : " AND l.ItemID = :item")
				+ itemClassSql(f, "i") + " GROUP BY ci.FacilityID, ci.CampID, cf.FacilityName, "
				+ "DATE_FORMAT(ci.IssueDate, '%Y-%m'), l.ItemID, i.ItemName");
		Query persons = em.createNativeQuery("SELECT ci.CampID, DATE_FORMAT(ci.IssueDate, '%Y-%m'), "
				+ "SUM(COALESCE(ci.PersonsScreened, 0)) FROM t_camp_issue ci WHERE (ci.Deleted IS NULL OR ci.Deleted = 0)"
				+ where + " GROUP BY ci.CampID, DATE_FORMAT(ci.IssueDate, '%Y-%m')");
		for (Query x : List.of(q, persons)) {
			x.setParameter("stores", stores.keySet());
			if (from != null) {
				x.setParameter("from", from);
			}
			if (to != null) {
				x.setParameter("to", to);
			}
			if (campId != null) {
				x.setParameter("camp", campId);
			}
		}
		if (itemId != null) {
			q.setParameter("item", itemId);
		}
		Map<String, Integer> screened = new HashMap<>();
		for (Object r : persons.getResultList()) {
			Object[] l = (Object[]) r;
			screened.put(toInt(l[0]) + "|" + l[1], toIntOrZero(l[2]));
		}
		int totalIssued = 0;
		int totalReturned = 0;
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			int issued = toIntOrZero(l[6]);
			int returned = toIntOrZero(l[7]);
			int consumed = issued - returned;
			Integer people = screened.get(toInt(l[1]) + "|" + l[3]);
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(toInt(l[0])));
			m.put("campID", toInt(l[1]));
			m.put("camp", l[2]);
			m.put("month", l[3]);
			m.put("itemID", toInt(l[4]));
			m.put("itemName", l[5]);
			m.put("issued", issued);
			m.put("returned", returned);
			m.put("consumed", consumed);
			m.put("personsScreened", people);
			m.put("usagePerPerson", people == null || people == 0 ? null
					: BigDecimal.valueOf(consumed).divide(BigDecimal.valueOf(people), 2, RoundingMode.HALF_UP));
			m.put("consumedValue", StockSupport.money(l[8]));
			t.rows.add(m);
			totalIssued += issued;
			totalReturned += returned;
		}
		sortRows(t, "month", "store", "camp", "itemName");
		t.summary.put("totalIssued", totalIssued);
		t.summary.put("totalReturned", totalReturned);
		t.summary.put("totalConsumed", totalIssued - totalReturned);
		return t;
	}

	/* ================================================================== */
	/* S10.3 Forecasting (STOP-700) and S10.4 Threshold (STOP-701)          */
	/* ================================================================== */

	/**
	 * Per item per store: average monthly consumption of the last N full months (issued out -
	 * returned), current stock, stock in transit, threshold (Min) and
	 * suggested = avg x months ahead + threshold - current stock - in transit (not below 0).
	 * Threshold report: only items at or below their Min (or out of stock), one month ahead.
	 */
	ReportTable forecast(StockContext ctx, Map<String, String> f, boolean thresholdOnly) {
		int months = Math.max(1, Math.min(24, intOr(f.get("months"), 3)));
		int ahead = thresholdOnly ? 1 : Math.max(1, Math.min(24, intOr(f.get("monthsAhead"), 3)));
		ReportTable t = thresholdOnly ? new ReportTable("threshold", "Threshold Report")
				: new ReportTable("forecast", "Forecasting Report");
		t.filters.put("consumptionMonths", months);
		if (!thresholdOnly) {
			t.filters.put("monthsAhead", ahead);
		}
		storeCols(t).col("itemName", "Item", 22).col("itemClass", "Class", 10)
				.col("avgMonthlyConsumption", "Avg Monthly Consumption", 9).col("currentStock", "Current Stock", 8)
				.col("inTransit", "In Transit", 8).col("thresholdLevel", "Threshold (Min)", 8)
				.col("monthsOfStock", "Months of Stock", 8).col("suggestedQty", "Suggested Qty", 8);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Integer itemId = intParam(f, "itemID");
		String itemFilter = itemId == null ? "" : " AND %s.ItemID = :item";
		LocalDate thisMonth = LocalDate.now().withDayOfMonth(1);
		Map<String, int[]> v = new LinkedHashMap<>(); // consumed, stock, inTransit, threshold(+1, 0 = none)
		Query cons = em.createNativeQuery("SELECT l.FacilityID, l.ItemID, "
				+ "SUM(CASE WHEN l.MovementType IN ('TRANSFER_OUT', 'CAMP_ISSUE') THEN l.OutQty ELSE 0 END) - "
				+ "SUM(CASE WHEN l.MovementType IN ('TRANSFER_CANCEL', 'CAMP_RETURN') THEN l.InQty ELSE 0 END) "
				+ "FROM t_stock_ledger l WHERE l.FacilityID IN (:stores) AND l.CreatedDate >= :from AND l.CreatedDate < :to"
				+ String.format(itemFilter, "l") + " GROUP BY l.FacilityID, l.ItemID")
				.setParameter("from", Date.valueOf(thisMonth.minusMonths(months))).setParameter("to", Date.valueOf(thisMonth));
		Query stock = em.createNativeQuery("SELECT s.FacilityID, s.ItemID, SUM(s.QuantityInHand) FROM t_itemstockentry s "
				+ "WHERE s.FacilityID IN (:stores) AND s.QuantityInHand > 0 AND (s.Deleted IS NULL OR s.Deleted = 0) "
				+ "AND (s.ExpiryDate IS NULL OR s.ExpiryDate >= CURDATE())" + String.format(itemFilter, "s")
				+ " GROUP BY s.FacilityID, s.ItemID");
		Query transit = em.createNativeQuery("SELECT m.ToFacilityID, l.ItemID, SUM(l.TransferredQuantity) "
				+ "FROM t_inventory_movement m JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID "
				+ "WHERE m.MovementType = 'TRANSFER' AND m.Deleted = 0 AND l.Deleted = 0 AND m.ToFacilityID IN (:stores) "
				+ "AND REPLACE(REPLACE(UPPER(m.Status), ' ', ''), '_', '') IN ('INTRANSIT', 'PARTIALLYRECEIVED') "
				+ "AND NOT EXISTS (SELECT 1 FROM t_inventory_movement_line rl JOIN t_inventory_movement rm "
				+ " ON rm.MovementID = rl.MovementID WHERE rl.AgainstMovementLineID = l.MovementLineID "
				+ " AND rm.MovementType = 'RECEIPT' AND rm.Deleted = 0 AND rl.Deleted = 0)" + String.format(itemFilter, "l")
				+ " GROUP BY m.ToFacilityID, l.ItemID");
		Query thr = em.createNativeQuery("SELECT m.FacilityID, m.ItemID, MAX(m.ThresholdLevel) FROM m_itemfacilitymapping m "
				+ "WHERE m.FacilityID IN (:stores) AND (m.Deleted IS NULL OR m.Deleted = 0)" + String.format(itemFilter, "m")
				+ " GROUP BY m.FacilityID, m.ItemID");
		Query[] qs = { cons, stock, transit, thr };
		for (int k = 0; k < qs.length; k++) {
			qs[k].setParameter("stores", stores.keySet());
			if (itemId != null) {
				qs[k].setParameter("item", itemId);
			}
			for (Object r : qs[k].getResultList()) {
				Object[] l = (Object[]) r;
				int[] a = v.computeIfAbsent(toInt(l[0]) + "|" + toInt(l[1]), x -> new int[4]);
				a[k] = k == 3 ? (l[2] == null ? 0 : toIntOrZero(l[2]) + 1) : toIntOrZero(l[2]);
			}
		}
		Set<Integer> itemIds = new LinkedHashSet<>();
		v.keySet().forEach(k -> itemIds.add(Integer.valueOf(k.split("\\|")[1])));
		Map<Integer, Object[]> items = itemInfo(itemIds);
		String wantClass = blank(f.get("itemClass")) ? null : StockSupport.normalizeItemClass(f.get("itemClass"));
		for (Map.Entry<String, int[]> e : v.entrySet()) {
			String[] k = e.getKey().split("\\|");
			Object[] it = items.get(Integer.valueOf(k[1]));
			if (it == null || (wantClass != null && !wantClass.equals(it[1]))) {
				continue;
			}
			int[] a = e.getValue();
			int consumed = Math.max(0, a[0]);
			Integer threshold = a[3] == 0 ? null : a[3] - 1;
			if (thresholdOnly && !(threshold != null && a[1] <= threshold) && !(a[1] == 0 && a[3] != 0)) {
				continue;
			}
			BigDecimal avg = BigDecimal.valueOf(consumed).divide(BigDecimal.valueOf(months), 1, RoundingMode.HALF_UP);
			int suggested = Math.max(0, avg.multiply(BigDecimal.valueOf(ahead)).setScale(0, RoundingMode.CEILING).intValue()
					+ (threshold == null ? 0 : threshold) - a[1] - a[2]);
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(Integer.valueOf(k[0])));
			m.put("itemID", Integer.valueOf(k[1]));
			m.put("itemName", it[0]);
			m.put("itemClass", it[1]);
			m.put("avgMonthlyConsumption", avg);
			m.put("currentStock", a[1]);
			m.put("inTransit", a[2]);
			m.put("thresholdLevel", threshold);
			m.put("monthsOfStock", avg.signum() == 0 ? null : BigDecimal.valueOf(a[1]).divide(avg, 1, RoundingMode.HALF_UP));
			m.put("suggestedQty", suggested);
			if (thresholdOnly) {
				m.put("status", a[1] == 0 ? "OutOfStock" : "BelowThreshold");
			}
			t.rows.add(m);
		}
		if (thresholdOnly) {
			t.col("status", "Status", 10);
		}
		sortRows(t, "store", "itemName");
		return t;
	}

	/* ================================================================== */
	/* S10.4 Near-Expiry / Expired Stock (STOP-701)                        */
	/* ================================================================== */

	ReportTable nearExpiry(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("nearExpiry", "Near-Expiry / Expired Stock");
		Integer days = intParam(f, "days");
		t.filters.put("days", days == null ? "item category alert days" : days);
		storeCols(t).col("itemName", "Item", 22).col("batchNo", "Batch", 10).col("expiryDate", "Expiry", 10)
				.col("daysToExpiry", "Days to Expiry", 7).col("quantity", "Quantity", 8).col("status", "Status", 10)
				.price("value", "Value", 10);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		String status = f.get("status");
		Query q = em.createNativeQuery("SELECT s.FacilityID, s.ItemID, TRIM(i.ItemName), s.BatchNo, s.ExpiryDate, "
				+ "SUM(s.QuantityInHand), SUM(CASE WHEN s.Quantity > 0 THEN s.TotalCostPrice * s.QuantityInHand / s.Quantity "
				+ "ELSE 0 END), DATEDIFF(s.ExpiryDate, CURDATE()) FROM t_itemstockentry s JOIN m_item i ON i.ItemID = s.ItemID "
				+ "LEFT JOIN m_itemcategory c ON c.ItemCategoryID = i.ItemCategoryID "
				+ "WHERE s.FacilityID IN (:stores) AND s.QuantityInHand > 0 AND (s.Deleted IS NULL OR s.Deleted = 0) "
				+ "AND s.ExpiryDate IS NOT NULL AND s.ExpiryDate <= DATE_ADD(CURDATE(), INTERVAL "
				+ (days == null ? "COALESCE(c.AlertBeforeDays, :def)" : ":days") + " DAY)" + itemClassSql(f, "i")
				+ " GROUP BY s.FacilityID, s.ItemID, i.ItemName, s.BatchNo, s.ExpiryDate ORDER BY s.ExpiryDate")
				.setParameter("stores", stores.keySet());
		if (days == null) {
			q.setParameter("def", support.nearExpiryDays());
		} else {
			q.setParameter("days", days);
		}
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			int left = toIntOrZero(l[7]);
			String st = left < 0 ? "Expired" : "NearExpiry";
			if (!blank(status) && !status.equalsIgnoreCase(st)) {
				continue;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(toInt(l[0])));
			m.put("itemID", toInt(l[1]));
			m.put("itemName", l[2]);
			m.put("batchNo", l[3]);
			m.put("expiryDate", StockSupport.dateStr(l[4]));
			m.put("daysToExpiry", left);
			m.put("quantity", toIntOrZero(l[5]));
			m.put("status", st);
			m.put("value", StockSupport.money(l[6]));
			t.rows.add(m);
		}
		return t;
	}

	/* ================================================================== */
	/* S10.5 Transfer Register and Pending Receipts (STOP-702)             */
	/* ================================================================== */

	ReportTable transfers(StockContext ctx, Map<String, String> f, boolean pendingOnly) {
		ReportTable t = pendingOnly ? new ReportTable("pendingReceipts", "Pending Receipts")
				: new ReportTable("transferRegister", "Transfer Register");
		int daysPending = Math.max(0, intOr(f.get("days"), 7));
		if (pendingOnly) {
			t.filters.put("daysPendingMoreThan", daysPending);
		}
		t.col("transferID", "Transfer ID", 7).col("transferNo", "Transfer No", 18).col("transferDate", "Date", 10)
				.col("fromStore", "From Store", 18).col("toStore", "To Store", 18).col("indentNo", "Indent No", 16)
				.col("status", "Status", 12).col("lines", "Lines", 5).col("sentQty", "Sent Qty", 7);
		if (!pendingOnly) {
			t.col("receivedQty", "Received Qty", 7).col("receiptNos", "Receipt No(s)", 18)
					.col("receivedDate", "Received On", 10);
		}
		t.col("ageingDays", pendingOnly ? "Days Pending" : "Ageing (days)", 7).price("value", "Value", 10);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Integer fromStore = intParam(f, "fromFacilityID");
		Integer toStore = intParam(f, "toFacilityID");
		Date from = dateParam(f, "fromDate");
		Date to = dateParam(f, "toDate");
		String status = f.get("status");
		StringBuilder where = new StringBuilder(" WHERE m.MovementType = 'TRANSFER' AND m.Deleted = 0");
		where.append(pendingOnly ? " AND m.ToFacilityID IN (:stores)"
				: " AND (m.FromFacilityID IN (:stores) OR m.ToFacilityID IN (:stores))");
		if (pendingOnly) {
			where.append(" AND REPLACE(REPLACE(UPPER(m.Status), ' ', ''), '_', '') IN ('INTRANSIT', 'PARTIALLYRECEIVED')"
					+ " AND DATEDIFF(CURDATE(), m.MovementDate) > :days");
		}
		if (fromStore != null) {
			where.append(" AND m.FromFacilityID = :fs");
		}
		if (toStore != null) {
			where.append(" AND m.ToFacilityID = :ts");
		}
		if (from != null) {
			where.append(" AND m.MovementDate >= :from");
		}
		if (to != null) {
			where.append(" AND m.MovementDate <= :to");
		}
		if (!blank(status) && !pendingOnly) {
			where.append(" AND REPLACE(REPLACE(UPPER(m.Status), ' ', ''), '_', '') = REPLACE(REPLACE(UPPER(:st), ' ', ''), '_', '')");
		}
		Query q = em.createNativeQuery("SELECT m.MovementID, m.MovementNumber, m.MovementDate, ff.FacilityName, tf.FacilityName, "
				+ "ir.IndentNumber, m.Status, "
				+ "(SELECT COUNT(*) FROM t_inventory_movement_line l WHERE l.MovementID = m.MovementID AND l.Deleted = 0), "
				+ "(SELECT SUM(l.TransferredQuantity) FROM t_inventory_movement_line l WHERE l.MovementID = m.MovementID AND l.Deleted = 0), "
				+ "(SELECT SUM(l.TransferredQuantity * COALESCE(l.UnitCost, 0)) FROM t_inventory_movement_line l "
				+ " WHERE l.MovementID = m.MovementID AND l.Deleted = 0), "
				+ "(SELECT SUM(rl.ActualQuantity) FROM t_inventory_movement rm JOIN t_inventory_movement_line rl "
				+ " ON rl.MovementID = rm.MovementID WHERE rm.MovementType = 'RECEIPT' AND rm.AgainstMovementID = m.MovementID "
				+ " AND rm.Deleted = 0 AND rl.Deleted = 0), "
				+ "(SELECT GROUP_CONCAT(rm.MovementNumber ORDER BY rm.MovementID SEPARATOR ', ') FROM t_inventory_movement rm "
				+ " WHERE rm.MovementType = 'RECEIPT' AND rm.AgainstMovementID = m.MovementID AND rm.Deleted = 0), "
				+ "(SELECT MAX(rm.MovementDate) FROM t_inventory_movement rm WHERE rm.MovementType = 'RECEIPT' "
				+ " AND rm.AgainstMovementID = m.MovementID AND rm.Deleted = 0) "
				+ "FROM t_inventory_movement m LEFT JOIN m_facility ff ON ff.FacilityID = m.FromFacilityID "
				+ "LEFT JOIN m_facility tf ON tf.FacilityID = m.ToFacilityID "
				+ "LEFT JOIN t_indent_request ir ON ir.IndentID = m.AgainstIndentID" + where
				+ " ORDER BY m.MovementDate DESC, m.MovementID DESC").setParameter("stores", stores.keySet());
		if (pendingOnly) {
			q.setParameter("days", daysPending);
		}
		if (fromStore != null) {
			q.setParameter("fs", fromStore);
		}
		if (toStore != null) {
			q.setParameter("ts", toStore);
		}
		if (from != null) {
			q.setParameter("from", from);
		}
		if (to != null) {
			q.setParameter("to", to);
		}
		if (!blank(status) && !pendingOnly) {
			q.setParameter("st", status);
		}
		q.setMaxResults(MAX_ROWS);
		LocalDate today = LocalDate.now();
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Date sent = StockSupport.toDate(l[2]);
			Date received = StockSupport.toDate(l[12]);
			String st = (String) l[6];
			boolean closed = st != null && (StockSupport.normStatus(st).equals("RECEIVED")
					|| StockSupport.normStatus(st).equals("CANCELLED"));
			LocalDate end = received != null && closed ? received.toLocalDate() : today;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("transferID", toInt(l[0]));
			m.put("transferNo", l[1]);
			m.put("transferDate", StockSupport.dateStr(l[2]));
			m.put("fromStore", l[3]);
			m.put("toStore", l[4]);
			m.put("indentNo", l[5]);
			m.put("status", st);
			m.put("lines", toIntOrZero(l[7]));
			m.put("sentQty", toIntOrZero(l[8]));
			m.put("value", StockSupport.money(l[9]));
			if (!pendingOnly) {
				m.put("receivedQty", toIntOrZero(l[10]));
				m.put("receiptNos", l[11]);
				m.put("receivedDate", StockSupport.dateStr(l[12]));
			}
			m.put("ageingDays", sent == null ? null : ChronoUnit.DAYS.between(sent.toLocalDate(), end));
			t.rows.add(m);
		}
		return t;
	}

	/* ================================================================== */
	/* S10.6 Discrepancy / Damage and Local Purchase (STOP-703)            */
	/* ================================================================== */

	ReportTable discrepancy(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("discrepancy", "Discrepancy / Damage Report");
		t.col("date", "Date", 10).col("transferNo", "Transfer No", 18).col("receiptNo", "Receipt No", 18)
				.col("senderStore", "Sender", 18).col("receiverStore", "Receiver", 18).col("itemName", "Item", 22)
				.col("batchNo", "Batch", 10).col("shortQty", "Short", 6).col("damagedQty", "Damaged", 6)
				.col("reason", "Reason", 12).col("remarks", "Remarks", 20).col("status", "Status", 10)
				.col("closedQty", "Closed Qty", 8).col("closures", "Closure (type qty, transfer)", 24)
				.col("closedBy", "Closed By", 12).col("closedDate", "Closed On", 10);
		// STOP-689: closures exist once db/stock_discrepancy_closure.sql has run
		boolean closures = ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES "
				+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_stock_discrepancy_closure'").getSingleResult())
				.intValue() > 0;
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Date from = dateParam(f, "fromDate");
		Date to = dateParam(f, "toDate");
		String reason = f.get("reason");
		String status = f.get("status");
		Query q = em.createNativeQuery("SELECT d.CreatedDate, tm.MovementNumber, rm.MovementNumber, sf.FacilityName, "
				+ "rf.FacilityName, TRIM(i.ItemName), d.BatchNo, d.ShortQty, d.DamagedQty, d.Reason, d.Remarks, d.Status, "
				+ "d.ClosedBy, d.ClosedDate, "
				+ (closures ? "COALESCE(d.ClosedQty, 0), (SELECT GROUP_CONCAT(CONCAT(c.ClosureType, ' ', c.Quantity, "
						+ "COALESCE(CONCAT(', ', cm.MovementNumber), '')) ORDER BY c.ClosureID SEPARATOR ' | ') "
						+ "FROM t_stock_discrepancy_closure c LEFT JOIN t_inventory_movement cm ON cm.MovementID = c.MovementID "
						+ "WHERE c.DiscrepancyID = d.DiscrepancyID) " : "0, NULL ")
				+ "FROM t_stock_discrepancy d "
				+ "LEFT JOIN t_inventory_movement tm ON tm.MovementID = d.TransferID "
				+ "LEFT JOIN t_inventory_movement rm ON rm.MovementID = d.ReceiptID "
				+ "LEFT JOIN m_facility sf ON sf.FacilityID = d.SenderFacilityID "
				+ "LEFT JOIN m_facility rf ON rf.FacilityID = d.ReceiverFacilityID LEFT JOIN m_item i ON i.ItemID = d.ItemID "
				+ "WHERE (d.SenderFacilityID IN (:stores) OR d.ReceiverFacilityID IN (:stores))"
				+ (from == null ? "" : " AND DATE(d.CreatedDate) >= :from") + (to == null ? "" : " AND DATE(d.CreatedDate) <= :to")
				+ (blank(reason) ? "" : " AND d.Reason = :reason") + (blank(status) ? "" : " AND d.Status = :status")
				+ " ORDER BY d.CreatedDate DESC").setParameter("stores", stores.keySet());
		if (from != null) {
			q.setParameter("from", from);
		}
		if (to != null) {
			q.setParameter("to", to);
		}
		if (!blank(reason)) {
			q.setParameter("reason", reason.trim());
		}
		if (!blank(status)) {
			q.setParameter("status", status.trim());
		}
		q.setMaxResults(MAX_ROWS);
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("date", StockSupport.timestampStr(l[0]));
			m.put("transferNo", l[1]);
			m.put("receiptNo", l[2]);
			m.put("senderStore", l[3]);
			m.put("receiverStore", l[4]);
			m.put("itemName", l[5]);
			m.put("batchNo", l[6]);
			m.put("shortQty", toIntOrZero(l[7]));
			m.put("damagedQty", toIntOrZero(l[8]));
			m.put("reason", l[9]);
			m.put("remarks", l[10]);
			m.put("status", l[11]);
			m.put("closedQty", toIntOrZero(l[14]));
			m.put("closures", l[15]);
			m.put("closedBy", l[12]);
			m.put("closedDate", StockSupport.timestampStr(l[13]));
			t.rows.add(m);
		}
		return t;
	}

	ReportTable localPurchase(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("localPurchase", "Local Purchase Report");
		storeCols(t).col("localPurchaseNo", "LP No", 18).col("date", "Date", 10).col("supplier", "Supplier", 18)
				.col("invoiceNo", "Invoice No", 12).col("invoiceDate", "Invoice Date", 10).col("itemName", "Item", 22)
				.col("batchNo", "Batch", 10).col("expiryDate", "Expiry", 10).col("quantity", "Qty", 6)
				.price("unitCost", "Unit Cost", 9).price("invoiceCost", "Invoice Cost", 10)
				.col("approvalStatus", "Approval", 10).col("actionBy", "Action By", 12).col("actionDate", "Action On", 10);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Date from = dateParam(f, "fromDate");
		Date to = dateParam(f, "toDate");
		String status = f.get("status");
		Integer supplierId = intParam(f, "supplierID");
		Integer itemId = intParam(f, "itemID");
		Query q = em.createNativeQuery("SELECT lp.PurchasingFacilityID, lp.LocalPurchaseNo, lp.CreatedDate, s.SupplierName, "
				+ "lp.InvoiceNo, lp.InvoiceDate, TRIM(i.ItemName), l.BatchNo, l.ExpiryDate, l.Quantity, l.UnitCost, "
				+ "lp.InvoiceCost, lp.ApprovalStatus, lp.ActionBy, lp.ActionDate FROM t_local_purchase lp "
				+ "JOIN t_local_purchase_line l ON l.LocalPurchaseID = lp.LocalPurchaseID AND l.Deleted = 0 "
				+ "LEFT JOIN m_supplier s ON s.SupplierID = lp.SupplierID LEFT JOIN m_item i ON i.ItemID = l.ItemID "
				+ "WHERE lp.Deleted = 0 AND lp.PurchasingFacilityID IN (:stores)"
				+ (from == null ? "" : " AND DATE(lp.CreatedDate) >= :from") + (to == null ? "" : " AND DATE(lp.CreatedDate) <= :to")
				+ (blank(status) ? "" : " AND UPPER(lp.ApprovalStatus) = UPPER(:status)")
				+ (supplierId == null ? "" : " AND lp.SupplierID = :sup") + (itemId == null ? "" : " AND l.ItemID = :item")
				+ " ORDER BY lp.CreatedDate DESC, lp.LocalPurchaseID DESC, l.LocalPurchaseLineID")
				.setParameter("stores", stores.keySet());
		if (from != null) {
			q.setParameter("from", from);
		}
		if (to != null) {
			q.setParameter("to", to);
		}
		if (!blank(status)) {
			q.setParameter("status", status.trim());
		}
		if (supplierId != null) {
			q.setParameter("sup", supplierId);
		}
		if (itemId != null) {
			q.setParameter("item", itemId);
		}
		q.setMaxResults(MAX_ROWS);
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(toInt(l[0])));
			m.put("localPurchaseNo", l[1]);
			m.put("date", StockSupport.timestampStr(l[2]));
			m.put("supplier", l[3]);
			m.put("invoiceNo", l[4]);
			m.put("invoiceDate", StockSupport.dateStr(l[5]));
			m.put("itemName", l[6]);
			m.put("batchNo", l[7]);
			m.put("expiryDate", StockSupport.dateStr(l[8]));
			m.put("quantity", toIntOrZero(l[9]));
			m.put("unitCost", StockSupport.money(l[10]));
			m.put("invoiceCost", StockSupport.money(l[11]));
			m.put("approvalStatus", l[12]);
			m.put("actionBy", l[13]);
			m.put("actionDate", StockSupport.timestampStr(l[14]));
			t.rows.add(m);
		}
		return t;
	}

	/* ================================================================== */
	/* S10.7 Stock Ledger (STOP-704)                                       */
	/* ================================================================== */

	ReportTable stockLedger(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("stockLedger", "Stock Ledger");
		storeCols(t).col("date", "Date", 16).col("itemName", "Item", 22).col("batchNo", "Batch", 10)
				.col("expiryDate", "Expiry", 10).col("movementType", "Movement", 14).col("refNo", "Reference", 18)
				.col("inQty", "In", 6).col("outQty", "Out", 6).col("balance", "Balance", 7).price("unitCost", "Unit Cost", 9)
				.col("createdBy", "By", 12);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		Integer itemId = intParam(f, "itemID");
		// STOP-697: one movement type (STOCK_ENTRY, TRANSFER_OUT, PATIENT_ISSUE ...)
		String movementType = blank(f.get("movementType")) ? null : f.get("movementType").trim();
		Date from = dateParam(f, "fromDate");
		Date to = dateParam(f, "toDate");
		t.filters.put("fromDate", from);
		t.filters.put("toDate", to);
		Map<String, Integer> balance = new HashMap<>();
		if (from != null) {
			Query o = em.createNativeQuery("SELECT l.FacilityID, l.ItemID, SUM(l.InQty) - SUM(l.OutQty) FROM t_stock_ledger l "
					+ "WHERE l.FacilityID IN (:stores) AND l.CreatedDate < :from" + (itemId == null ? "" : " AND l.ItemID = :item")
					+ " GROUP BY l.FacilityID, l.ItemID").setParameter("stores", stores.keySet()).setParameter("from", from);
			if (itemId != null) {
				o.setParameter("item", itemId);
			}
			for (Object r : o.getResultList()) {
				Object[] l = (Object[]) r;
				balance.put(toInt(l[0]) + "|" + toInt(l[1]), toIntOrZero(l[2]));
			}
		}
		Query q = em.createNativeQuery("SELECT l.FacilityID, l.CreatedDate, l.ItemID, TRIM(i.ItemName), l.BatchNo, l.ExpiryDate, "
				+ "l.MovementType, l.RefNo, l.InQty, l.OutQty, l.UnitCost, l.CreatedBy FROM t_stock_ledger l "
				+ "LEFT JOIN m_item i ON i.ItemID = l.ItemID WHERE l.FacilityID IN (:stores)"
				+ (itemId == null ? "" : " AND l.ItemID = :item") + (movementType == null ? "" : " AND l.MovementType = :mt")
				+ (from == null ? "" : " AND l.CreatedDate >= :from")
				+ (to == null ? "" : " AND l.CreatedDate < DATE_ADD(:to, INTERVAL 1 DAY)") + itemClassSql(f, "i")
				+ " ORDER BY l.FacilityID, i.ItemName, l.ItemID, l.CreatedDate, l.LedgerID").setParameter("stores", stores.keySet());
		if (itemId != null) {
			q.setParameter("item", itemId);
		}
		if (movementType != null) {
			q.setParameter("mt", movementType);
		}
		if (from != null) {
			q.setParameter("from", from);
		}
		if (to != null) {
			q.setParameter("to", to);
		}
		q.setMaxResults(MAX_ROWS);
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			String key = toInt(l[0]) + "|" + toInt(l[2]);
			int in = toIntOrZero(l[8]);
			int out = toIntOrZero(l[9]);
			int bal = balance.getOrDefault(key, 0) + in - out;
			balance.put(key, bal);
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(toInt(l[0])));
			m.put("date", StockSupport.timestampStr(l[1]));
			m.put("itemID", toInt(l[2]));
			m.put("itemName", l[3]);
			m.put("batchNo", l[4]);
			m.put("expiryDate", StockSupport.dateStr(l[5]));
			m.put("movementType", l[6]);
			m.put("refNo", l[7]);
			m.put("inQty", in);
			m.put("outQty", out);
			// the running balance needs every movement: not shown when one movement type is filtered
			m.put("balance", movementType == null ? bal : null);
			m.put("unitCost", StockSupport.money(l[10]));
			m.put("createdBy", l[11]);
			t.rows.add(m);
		}
		return t;
	}

	/* ================================================================== */
	/* S10.8 Asset Register and Warranty Expiry (STOP-705)                 */
	/* ================================================================== */

	ReportTable assets(StockContext ctx, Map<String, String> f, boolean warrantyOnly) {
		ReportTable t = warrantyOnly ? new ReportTable("warrantyExpiry", "Warranty Expiry")
				: new ReportTable("assetRegister", "Asset Register");
		int days = intOr(f.get("days"), 30);
		if (warrantyOnly) {
			if (days != 30 && days != 60 && days != 90) {
				throw StockException.invalid("days must be 30, 60 or 90");
			}
			t.filters.put("days", days);
		}
		storeCols(t).col("assetType", "Type of Asset", 14).col("assetName", "Asset", 16).col("model", "Model", 14)
				.col("serialNumber", "Serial No", 16).col("warrantyUpTo", "Warranty Up To", 10);
		if (warrantyOnly) {
			t.col("daysLeft", "Days Left", 6);
		}
		t.col("status", "Status", 8).col("invoiceNo", "Invoice No", 12).col("invoiceDate", "Invoice Date", 10)
				.price("perItemRate", "Rate", 10);
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return t;
		}
		String type = f.get("assetType");
		Query q = em.createNativeQuery("SELECT e.FacilityID, c.AssetType, c.AssetName, e.Model, u.SerialNumber, u.WarrantyUpTo, "
				+ "u.Status, e.InvoiceNumber, e.InvoiceDate, e.PerItemRate, DATEDIFF(u.WarrantyUpTo, CURDATE()) "
				+ "FROM t_asset_unit u JOIN t_asset_entry e ON e.AssetEntryID = u.AssetEntryID "
				+ "LEFT JOIN m_asset_category c ON c.AssetCategoryID = u.AssetCategoryID WHERE e.FacilityID IN (:stores)"
				+ (blank(type) ? "" : " AND c.AssetType = :type")
				+ (warrantyOnly ? " AND u.WarrantyUpTo BETWEEN CURDATE() AND DATE_ADD(CURDATE(), INTERVAL :days DAY)" : "")
				+ " ORDER BY " + (warrantyOnly ? "u.WarrantyUpTo, " : "") + "e.FacilityID, c.AssetType, c.AssetName, u.SerialNumber")
				.setParameter("stores", stores.keySet());
		if (!blank(type)) {
			q.setParameter("type", type.trim());
		}
		if (warrantyOnly) {
			q.setParameter("days", days);
		}
		q.setMaxResults(MAX_ROWS);
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			putStore(m, stores.get(toInt(l[0])));
			m.put("assetType", l[1]);
			m.put("assetName", l[2]);
			m.put("model", l[3]);
			m.put("serialNumber", l[4]);
			m.put("warrantyUpTo", StockSupport.dateStr(l[5]));
			if (warrantyOnly) {
				m.put("daysLeft", toInt(l[10]));
			}
			m.put("status", l[6]);
			m.put("invoiceNo", l[7]);
			m.put("invoiceDate", StockSupport.dateStr(l[8]));
			m.put("perItemRate", StockSupport.money(l[9]));
			t.rows.add(m);
		}
		return t;
	}

	/* ================================================================== */
	/* S10.9 Inventory User List and Bulk Upload Log (STOP-706)            */
	/* ================================================================== */

	ReportTable userList(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("userList", "Inventory User List");
		t.col("userName", "User Name", 14).col("name", "Name", 18).col("role", "Role", 16).col("state", "State", 12)
				.col("district", "District", 12).col("block", "Block / TU", 12).col("store", "Store", 18)
				.col("serviceLine", "Serviceline", 12).col("level", "Level", 8).col("status", "Status", 8);
		StringBuilder sql = new StringBuilder("SELECT u.UserName, TRIM(CONCAT(COALESCE(u.FirstName, ''), ' ', "
				+ "COALESCE(u.LastName, ''))), r.RoleName, COALESCE(fs.StateName, ps.StateName), fd.DistrictName, "
				+ "fb.BlockName, f.FacilityName, t.FacilityTypeName, f.StateID, f.DistrictID, f.BlockID, usr.Deleted, "
				+ "u.Deleted, psm.StateID, usr.USRMappingID, sm.ServiceName FROM m_UserServiceRoleMapping usr "
				+ "JOIN m_user u ON u.UserID = usr.UserID "
				+ "LEFT JOIN m_role r ON r.RoleID = usr.RoleID "
				+ "JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
				+ "JOIN m_servicemaster sm ON sm.ServiceID = psm.ServiceID LEFT JOIN m_state ps ON ps.StateID = psm.StateID "
				+ "LEFT JOIN m_facility f ON f.FacilityID = usr.FacilityID "
				+ "LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID "
				+ "LEFT JOIN m_state fs ON fs.StateID = f.StateID LEFT JOIN m_district fd ON fd.DistrictID = f.DistrictID "
				+ "LEFT JOIN m_districtblock fb ON fb.BlockID = f.BlockID "
				// stock is held per serviceline (Inventory, Stop TB, MMU ...): a mapping counts when it is
				// under the Inventory serviceline or its work location is a store
				+ "WHERE (LOWER(sm.ServiceName) = LOWER(:svc) OR (usr.FacilityID IS NOT NULL "
				+ "AND (LOWER(t.FacilityTypeName) LIKE '%store%' OR LOWER(f.FacilityName) LIKE '%store%')))");
		Map<String, Object> p = new HashMap<>();
		p.put("svc", inventoryServiceLine);
		if (!(ctx.globalViewer || ctx.isLevel(StockContext.NATIONAL))) {
			if (ctx.isLevel(StockContext.STATE)) {
				sql.append(" AND COALESCE(f.StateID, psm.StateID) = :cs");
				p.put("cs", ctx.stateId);
			} else if (ctx.isLevel(StockContext.DISTRICT)) {
				sql.append(" AND f.DistrictID = :cd");
				p.put("cd", ctx.districtId);
			} else {
				sql.append(" AND usr.FacilityID = :cf");
				p.put("cf", ctx.storeId);
			}
		}
		Integer stateId = intParam(f, "stateID");
		if (stateId != null) {
			sql.append(" AND COALESCE(f.StateID, psm.StateID) = :st");
			p.put("st", stateId);
		}
		Integer roleId = intParam(f, "roleID");
		if (roleId != null) {
			sql.append(" AND usr.RoleID = :role");
			p.put("role", roleId);
		}
		if (!blank(f.get("role"))) {
			sql.append(" AND r.RoleName = :roleName");
			p.put("roleName", f.get("role").trim());
		}
		sql.append(" ORDER BY u.UserName, r.RoleName");
		Query q = em.createNativeQuery(sql.toString());
		p.forEach(q::setParameter);
		q.setMaxResults(MAX_ROWS);
		String wantLevel = level(f.get("level"));
		String wantStatus = f.get("status");
		for (Object r : q.getResultList()) {
			Object[] l = (Object[]) r;
			String level = StockSupport.levelFromTypeName((String) l[7]);
			if (level == null && l[6] != null) {
				level = StockSupport.levelOf(toInt(l[8]), toInt(l[9]), toInt(l[10]));
			}
			if (level == null) {
				level = toInt(l[13]) == null ? StockContext.NATIONAL : StockContext.STATE;
			}
			boolean active = !Boolean.TRUE.equals(StockSupport.toBool(l[11])) && !Boolean.TRUE.equals(StockSupport.toBool(l[12]));
			String status = active ? "Active" : "Inactive";
			if ((wantLevel != null && !wantLevel.equals(level)) || (!blank(wantStatus) && !wantStatus.equalsIgnoreCase(status))) {
				continue;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("usrMappingID", toInt(l[14]));
			m.put("userName", l[0]);
			m.put("name", l[1]);
			m.put("role", l[2]);
			m.put("state", l[3]);
			m.put("district", l[4]);
			m.put("block", l[5]);
			m.put("store", l[6]);
			m.put("serviceLine", l[15]);
			m.put("level", level);
			m.put("status", status);
			t.rows.add(m);
		}
		if (blank(wantStatus) || "Active".equalsIgnoreCase(wantStatus)) {
			addAdminStoreUsers(ctx, f, t);
		}
		sortRows(t, "userName", "role");
		return t;
	}

	/**
	 * Provider Admins (Provider Admin - Provider Mapping, role 11) have no store on the mapping:
	 * their store is the facility at their admin level and location (see IndentAccess.resolveAdminStores),
	 * which is how they use every stock screen. Listed when that store is in the viewer's scope and
	 * matches the state / level filters; role filters match the admin type (e.g. "State Admin").
	 */
	@SuppressWarnings("unchecked")
	private void addAdminStoreUsers(StockContext ctx, Map<String, String> f, ReportTable t) {
		if (indentAccess == null) {
			return;
		}
		Integer roleId = intParam(f, "roleID");
		if (roleId != null && roleId != PROVIDER_ADMIN_ROLE_ID) {
			return;
		}
		String wantRole = blank(f.get("role")) ? null : f.get("role").trim();
		Map<Integer, Store> stores = scope(ctx, f);
		if (stores.isEmpty()) {
			return;
		}
		List<Object[]> admins = em.createNativeQuery("SELECT DISTINCT usr.UserID, u.UserName, "
				+ "TRIM(CONCAT(COALESCE(u.FirstName, ''), ' ', COALESCE(u.LastName, ''))), usr.USRMappingID, sm.ServiceName "
				+ "FROM m_UserServiceRoleMapping usr JOIN m_user u ON u.UserID = usr.UserID "
				+ "JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
				+ "JOIN m_servicemaster sm ON sm.ServiceID = psm.ServiceID "
				+ "WHERE usr.RoleID = :role AND usr.FacilityID IS NULL AND usr.Deleted = 0 "
				+ "AND (u.Deleted IS NULL OR u.Deleted = 0) ORDER BY usr.UserID, usr.USRMappingID")
				.setParameter("role", PROVIDER_ADMIN_ROLE_ID).setMaxResults(MAX_ROWS).getResultList();
		Map<Integer, Object[]> user = new LinkedHashMap<>();
		Map<Integer, String> serviceOfMapping = new HashMap<>();
		for (Object[] a : admins) {
			user.putIfAbsent(toInt(a[0]), a);
			serviceOfMapping.put(toInt(a[3]), (String) a[4]);
		}
		Set<String> seen = new LinkedHashSet<>();
		for (Map.Entry<Integer, Object[]> e : user.entrySet()) {
			List<IndentAccess.StoreContext> found;
			try {
				found = indentAccess.resolveAdminStores(e.getKey(), null);
			} catch (RuntimeException ex) {
				continue;
			}
			for (IndentAccess.StoreContext sc : found) {
				Store store = sc.facilityId == null ? null : stores.get(sc.facilityId);
				if (store == null || (wantRole != null && !wantRole.equalsIgnoreCase(sc.roleName))
						|| !seen.add(e.getKey() + "|" + sc.facilityId)) {
					continue;
				}
				Object[] a = e.getValue();
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("usrMappingID", sc.usrMappingId);
				m.put("userName", a[1]);
				m.put("name", a[2]);
				m.put("role", sc.roleName);
				m.put("state", store.state);
				m.put("district", store.district);
				m.put("block", store.block);
				m.put("store", store.name);
				m.put("serviceLine", serviceOfMapping.getOrDefault(sc.usrMappingId, (String) a[4]));
				m.put("level", store.level);
				m.put("status", "Active");
				t.rows.add(m);
			}
		}
	}

	/** RoleID of Provider Admin - Provider Mapping rows. */
	private static final int PROVIDER_ADMIN_ROLE_ID = 11;

	/**
	 * Bulk uploads from the audit trail (S9.3): user bulk registrations (rows added, rejected and the
	 * uploader) and the receipt Excel uploads of Stock > Receipt (logged as STOCK_DOCUMENT / RECEIPT_UPLOAD),
	 * newest first, limited to the viewer's location as the audit log is.
	 */
	ReportTable bulkUploadLog(StockContext ctx, Map<String, String> f) {
		ReportTable t = new ReportTable("bulkUploadLog", "Bulk Upload Log");
		t.col("auditID", "Log ID", 7).col("date", "Date", 16).col("uploadType", "Upload", 16).col("uploadedBy", "Uploaded By", 14)
				.col("rowsInFile", "Rows in File", 7).col("rowsAdded", "Rows Added", 7).col("rowsRejected", "Rows Rejected", 7)
				.col("fileName", "File", 16).col("hasFile", "File Kept", 6);
		List<Map<String, Object>> found = new ArrayList<>();
		found.addAll(auditRows(ctx, f, "USER_BULK_UPLOAD"));
		List<Integer> documentIds = new ArrayList<>();
		for (Map<String, Object> a : auditRows(ctx, f, "STOCK_DOCUMENT")) {
			if ("UPLOAD".equals(a.get("action")) && "RECEIPT_UPLOAD".equals(String.valueOf(a.get("newValue")))) {
				found.add(a);
				if (a.get("entityID") != null) {
					documentIds.add(toInt(a.get("entityID")));
				}
			}
		}
		Map<Integer, String> documentNames = new HashMap<>();
		if (!documentIds.isEmpty()) {
			for (Object r : em.createNativeQuery("SELECT DocumentID, FileName FROM t_stock_document WHERE DocumentID IN (:ids)")
					.setParameter("ids", documentIds).getResultList()) {
				Object[] l = (Object[]) r;
				documentNames.put(toInt(l[0]), (String) l[1]);
			}
		}
		found.sort((x, y) -> Integer.compare(toIntOrZero(y.get("auditID")), toIntOrZero(x.get("auditID"))));
		for (Map<String, Object> a : found) {
			boolean receipt = "STOCK_DOCUMENT".equals(a.get("entityType"));
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("auditID", a.get("auditID"));
			m.put("date", a.get("createdDate"));
			m.put("uploadType", receipt ? "Receipt Excel upload" : "User bulk upload");
			m.put("uploadedBy", a.get("createdBy"));
			Integer total = null;
			Integer added = null;
			Integer rejected = null;
			if (!receipt) {
				try {
					JsonObject nv = JsonParser.parseString(String.valueOf(a.get("newValue"))).getAsJsonObject();
					total = nv.has("records") ? nv.get("records").getAsInt() : null;
					added = nv.has("added") && !nv.get("added").isJsonNull() ? nv.get("added").getAsInt() : null;
					rejected = nv.has("rejected") && !nv.get("rejected").isJsonNull() ? nv.get("rejected").getAsInt() : null;
				} catch (RuntimeException e) {
					// older entry without counts
				}
			}
			m.put("rowsInFile", total);
			m.put("rowsAdded", added);
			m.put("rowsRejected", rejected);
			// a receipt file is kept with its receipt (Stock > Receipt), not in the audit log's file store
			m.put("fileName", receipt ? documentNames.get(toInt(a.get("entityID"))) : a.get("fileName"));
			m.put("hasFile", receipt ? Boolean.FALSE : a.get("hasFile"));
			t.rows.add(m);
		}
		return t;
	}

	/** Audit rows of one entity type for the report's dates and user name, all pages (at most 50,000). */
	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> auditRows(StockContext ctx, Map<String, String> f, String entityType) {
		Map<String, String> af = new HashMap<>();
		af.put("pageSize", "500");
		for (String k : new String[] { "fromDate", "toDate", "userName" }) {
			if (!blank(f.get(k))) {
				af.put(k, f.get(k));
			}
		}
		af.put("entityType", entityType);
		List<Map<String, Object>> out = new ArrayList<>();
		for (int page = 1; page <= 100; page++) {
			af.put("pageNo", String.valueOf(page));
			List<Map<String, Object>> rows = (List<Map<String, Object>>) audit.list(ctx, af).get("rows");
			out.addAll(rows);
			if (rows.size() < 500) {
				break;
			}
		}
		return out;
	}

	/* ================================================================== */
	/* helpers                                                             */
	/* ================================================================== */

	/** itemID -> {name, class}. */
	private Map<Integer, Object[]> itemInfo(Collection<Integer> ids) {
		Map<Integer, Object[]> out = new HashMap<>();
		if (ids.isEmpty()) {
			return out;
		}
		for (Object r : em.createNativeQuery("SELECT i.ItemID, TRIM(i.ItemName), i.IsMedical FROM m_item i WHERE i.ItemID IN (:ids)")
				.setParameter("ids", ids).getResultList()) {
			Object[] l = (Object[]) r;
			out.put(toInt(l[0]), new Object[] { l[1], cls(l[2]) });
		}
		return out;
	}

	private static String cls(Object isMedical) {
		return Boolean.TRUE.equals(StockSupport.toBool(isMedical)) ? "Medicines" : "Consumables";
	}

	private static String itemClassSql(Map<String, String> f, String alias) {
		if (blank(f.get("itemClass")) || "all".equalsIgnoreCase(f.get("itemClass").trim())) {
			return "";
		}
		return StockSupport.isMedicines(StockSupport.normalizeItemClass(f.get("itemClass")))
				? " AND " + alias + ".IsMedical = 1" : " AND (" + alias + ".IsMedical IS NULL OR " + alias + ".IsMedical = 0)";
	}

	private static String level(String v) {
		if (blank(v)) {
			return null;
		}
		String l = v.replaceAll("[\\s/_-]", "").toLowerCase(Locale.ROOT);
		switch (l) {
		case "national":
			return StockContext.NATIONAL;
		case "state":
			return StockContext.STATE;
		case "district":
			return StockContext.DISTRICT;
		case "block":
		case "tu":
		case "blocktu":
			return StockContext.BLOCK;
		default:
			throw StockException.invalid("level must be National, State, District or Block/TU");
		}
	}

	@SuppressWarnings("unchecked")
	private static void sortRows(ReportTable t, String... keys) {
		t.rows.sort((a, b) -> {
			for (String k : keys) {
				Object x = a.get(k);
				Object y = b.get(k);
				int c = x == null ? (y == null ? 0 : 1) : y == null ? -1
						: (x instanceof Comparable && x.getClass() == y.getClass() ? ((Comparable<Object>) x).compareTo(y)
								: x.toString().compareToIgnoreCase(y.toString()));
				if (c != 0) {
					return c;
				}
			}
			return 0;
		});
	}

	static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	static int intOr(String v, int def) {
		try {
			return blank(v) ? def : Integer.parseInt(v.trim());
		} catch (NumberFormatException e) {
			throw StockException.invalid("Expected a whole number, got " + v);
		}
	}

	static Integer intParam(Map<String, String> f, String key) {
		String v = f.get(key);
		if (blank(v)) {
			return null;
		}
		try {
			return Integer.valueOf(v.trim());
		} catch (NumberFormatException e) {
			throw StockException.invalid(key + " must be a whole number");
		}
	}

	static Date dateParam(Map<String, String> f, String key) {
		String v = f.get(key);
		if (blank(v)) {
			return null;
		}
		try {
			return Date.valueOf(v.trim());
		} catch (IllegalArgumentException e) {
			throw StockException.invalid(key + " must be yyyy-MM-dd");
		}
	}
}
