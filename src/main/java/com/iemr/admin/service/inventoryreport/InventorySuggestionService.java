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

import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iemr.admin.service.inventoryreport.InventoryReportsService.Store;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Smart Inventory Suggestions (spec of Dec 16, 2026): four read-only answers for the admin's stores,
 * each from a fixed formula over stock, batch, ledger, transfer and indent data. Nothing is saved
 * here; the UI opens Raise Indent / Stock Transfer prefilled and the admin submits as today.
 * <ul>
 * <li>daysOfStock: items that will run out, days left and quantity to order;</li>
 * <li>rebalance: open indent lines a soon-expiring batch of the approver's store can fill (v1.1);</li>
 * <li>expiringStock: batches expiring soon, whether or not an indent asks for them (v1.1);</li>
 * <li>myTasks: what the admin should act on today (type codes, no text);</li>
 * <li>summary: the three header numbers.</li>
 * </ul>
 * Scope: the admin's location and below (Block: own store, District: district and its blocks,
 * State: the state), stores of the service line asked. Settings come from
 * inventory.suggestions.[serviceID.]&lt;name&gt; with the spec's defaults.
 */
@Service
public class InventorySuggestionService {

	/** Outward stock: issues to patients, camp issues and transfers out; returns and cancels net off. */
	private static final String OUT_TYPES = "'CAMP_ISSUE','TRANSFER_OUT','PATIENT_ISSUE'";
	private static final String BACK_TYPES = "'CAMP_RETURN','TRANSFER_CANCEL'";
	private static final int MAX_PAGE = 100;

	@PersistenceContext
	private EntityManager em;

	private final InventoryReportsService reports;
	private final Environment env;

	public InventorySuggestionService(InventoryReportsService reports, Environment env) {
		this.reports = reports;
		this.env = env;
	}

	/* ============================== settings ============================== */

	/** Spec defaults; inventory.suggestions.&lt;serviceID&gt;.&lt;name&gt; overrides inventory.suggestions.&lt;name&gt;. */
	static final class Settings {
		int windowDays = 30;
		int coverDays = 45;
		int alertDays = 14;
		int criticalDays = 3;
		int warningDays = 7;
		int expiryWithinDays = 90;
		int minTransferQty = 10;
		int oldTaskDays = 3;
		int expiringSoonDays = 30;
		int draftIndentDays = 2;
	}

	Settings settings(Integer serviceId) {
		Settings s = new Settings();
		s.windowDays = setting(serviceId, "windowDays", s.windowDays);
		s.coverDays = setting(serviceId, "coverDays", s.coverDays);
		s.alertDays = setting(serviceId, "alertDays", s.alertDays);
		s.criticalDays = setting(serviceId, "criticalDays", s.criticalDays);
		s.warningDays = setting(serviceId, "warningDays", s.warningDays);
		s.expiryWithinDays = setting(serviceId, "expiryWithinDays", s.expiryWithinDays);
		s.minTransferQty = setting(serviceId, "minTransferQty", s.minTransferQty);
		s.oldTaskDays = setting(serviceId, "oldTaskDays", s.oldTaskDays);
		s.expiringSoonDays = setting(serviceId, "expiringSoonDays", s.expiringSoonDays);
		s.draftIndentDays = setting(serviceId, "draftIndentDays", s.draftIndentDays);
		return s;
	}

	private int setting(Integer serviceId, String name, int def) {
		String v = serviceId == null ? null : env.getProperty("inventory.suggestions." + serviceId + "." + name);
		if (v == null) {
			v = env.getProperty("inventory.suggestions." + name);
		}
		try {
			return v == null ? def : Integer.parseInt(v.trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	/* ============================== context ============================== */

	/** The user's ProviderServiceMapID for a service line (e.g. StopTB), so the store context is that line's. */
	@Transactional(readOnly = true)
	public Integer providerServiceMapFor(Integer userId, Integer serviceId) {
		List<?> rows = em.createNativeQuery("SELECT usr.ProviderServiceMapID FROM m_userservicerolemapping usr "
				+ "JOIN m_providerservicemapping p ON p.ProviderServiceMapID = usr.ProviderServiceMapID "
				+ "WHERE usr.UserID = :u AND p.ServiceID = :s AND usr.Deleted = 0 "
				+ "ORDER BY CASE WHEN usr.FacilityID IS NULL THEN 1 ELSE 0 END, usr.USRMappingID")
				.setParameter("u", userId).setParameter("s", serviceId).setMaxResults(1).getResultList();
		if (rows.isEmpty()) {
			throw StockException.forbidden("You are not mapped to service " + serviceId);
		}
		return toInt(rows.get(0));
	}

	/** Stores in scope: caller's location and below, of the service line, narrowed by storeIds (403 when outside). */
	Map<Integer, Store> stores(StockContext ctx, Integer serviceId, JsonObject body) {
		Map<Integer, Store> all = reports.scope(ctx, new HashMap<>());
		if (!all.isEmpty() && serviceId != null) {
			@SuppressWarnings("unchecked")
			List<Object> keep = em.createNativeQuery("SELECT f.FacilityID FROM m_facility f "
					+ "LEFT JOIN m_providerservicemapping fp ON fp.ProviderServiceMapID = f.ProviderServiceMapID "
					+ "WHERE f.FacilityID IN (:ids) AND (fp.ServiceID = :s OR EXISTS (SELECT 1 FROM "
					+ "m_userservicerolemapping u JOIN m_providerservicemapping p ON p.ProviderServiceMapID = "
					+ "u.ProviderServiceMapID WHERE u.FacilityID = f.FacilityID AND u.Deleted = 0 AND p.ServiceID = :s) "
					+ "OR (fp.ServiceID IS NULL AND NOT EXISTS (SELECT 1 FROM m_userservicerolemapping u2 "
					+ "WHERE u2.FacilityID = f.FacilityID AND u2.Deleted = 0)))")
					.setParameter("ids", all.keySet()).setParameter("s", serviceId).getResultList();
			Set<Integer> ok = new HashSet<>();
			keep.forEach(k -> ok.add(toInt(k)));
			all.keySet().retainAll(ok);
		}
		List<Integer> asked = ints(body, "storeIds");
		if (asked.isEmpty()) {
			return all;
		}
		Map<Integer, Store> out = new LinkedHashMap<>();
		for (Integer id : asked) {
			Store s = all.get(id);
			if (s == null) {
				throw StockException.forbidden("Store " + id + " is outside your stores");
			}
			out.put(id, s);
		}
		return out;
	}

	/** The admin's own stores: stores in scope at the admin's own level (where approvals and receipts happen). */
	private Map<Integer, Store> ownStores(StockContext ctx, Map<Integer, Store> scope) {
		Map<Integer, Store> own = new LinkedHashMap<>();
		scope.forEach((id, s) -> {
			if (Objects.equals(id, ctx.storeId) || (ctx.level != null && ctx.level.equals(s.level))) {
				own.put(id, s);
			}
		});
		return own;
	}

	/* ============================== stock figures ============================== */

	/** Per store and item: usable stock, incoming, outward quantity in the window, threshold, open indent. */
	static final class Stat {
		Integer facilityId;
		Integer itemId;
		int usable;
		int incoming;
		int outward;
		Integer threshold;
		Integer openIndentId;
		double avgDailyUse;
		Integer daysLeft;
		String severity;
		int suggestedQty;
	}

	private Map<String, Stat> stats(Collection<Integer> stores, Settings cfg) {
		Map<String, Stat> m = new LinkedHashMap<>();
		if (stores.isEmpty()) {
			return m;
		}
		for (Object[] r : rows("SELECT e.FacilityID, e.ItemID, SUM(e.QuantityInHand) FROM t_itemstockentry e "
				+ "WHERE e.FacilityID IN (:s) AND (e.Deleted IS NULL OR e.Deleted = 0) AND e.QuantityInHand > 0 "
				+ "AND (e.ExpiryDate IS NULL OR e.ExpiryDate >= CURDATE()) GROUP BY e.FacilityID, e.ItemID", stores, null)) {
			stat(m, r).usable = toIntOrZero(r[2]);
		}
		Date since = Date.valueOf(LocalDate.now().minusDays(cfg.windowDays));
		for (Object[] r : rows("SELECT l.FacilityID, l.ItemID, SUM(CASE WHEN l.MovementType IN (" + OUT_TYPES
				+ ") THEN l.OutQty ELSE 0 END) - SUM(CASE WHEN l.MovementType IN (" + BACK_TYPES + ") THEN l.InQty "
				+ "ELSE 0 END) FROM t_stock_ledger l WHERE l.FacilityID IN (:s) AND l.CreatedDate >= :since "
				+ "GROUP BY l.FacilityID, l.ItemID", stores, since)) {
			stat(m, r).outward = Math.max(0, toIntOrZero(r[2]));
		}
		for (Object[] r : rows("SELECT m.ToFacilityID, l.ItemID, SUM(l.TransferredQuantity) FROM t_inventory_movement m "
				+ "JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID AND (l.Deleted IS NULL OR l.Deleted = 0) "
				+ "WHERE m.MovementType = 'TRANSFER' AND m.Status IN ('In Transit', 'Partially Received') "
				+ "AND (m.Deleted IS NULL OR m.Deleted = 0) AND m.ToFacilityID IN (:s) " + NOT_RECEIVED
				+ " GROUP BY m.ToFacilityID, l.ItemID", stores, null)) {
			stat(m, r).incoming += toIntOrZero(r[2]);
		}
		for (Object[] r : rows("SELECT r.FromFacilityID, i.ItemID, SUM(GREATEST(COALESCE(i.ApprovedQty, 0) - "
				+ "COALESCE(i.FulfilledQty, 0), 0)) FROM t_indent_request r JOIN t_indent_item i ON i.IndentID = r.IndentID "
				+ "AND i.Deleted = 0 WHERE r.Deleted = 0 AND r.FromFacilityID IN (:s) AND r.Status IN ('Approved', "
				+ "'Partially Approved') AND i.Status IN ('Approved', 'Partially Approved') AND i.ItemID IS NOT NULL "
				+ "GROUP BY r.FromFacilityID, i.ItemID", stores, null)) {
			stat(m, r).incoming += toIntOrZero(r[2]);
		}
		for (Object[] r : rows("SELECT f.FacilityID, f.ItemID, MAX(f.ThresholdLevel) FROM m_itemfacilitymapping f "
				+ "WHERE f.FacilityID IN (:s) AND (f.Deleted IS NULL OR f.Deleted = 0) AND f.ThresholdLevel IS NOT NULL "
				+ "GROUP BY f.FacilityID, f.ItemID", stores, null)) {
			stat(m, r).threshold = toInt(r[2]);
		}
		for (Object[] r : rows("SELECT r.FromFacilityID, i.ItemID, MAX(r.IndentID) FROM t_indent_request r "
				+ "JOIN t_indent_item i ON i.IndentID = r.IndentID AND i.Deleted = 0 WHERE r.Deleted = 0 "
				+ "AND r.FromFacilityID IN (:s) AND i.ItemID IS NOT NULL AND (r.Status IN ('Draft', 'Submitted', 'Hold') "
				+ "OR (r.Status IN ('Approved', 'Partially Approved') AND i.Status IN ('Approved', 'Partially Approved') "
				+ "AND COALESCE(i.ApprovedQty, 0) > COALESCE(i.FulfilledQty, 0))) GROUP BY r.FromFacilityID, i.ItemID",
				stores, null)) {
			Stat s = m.get(toInt(r[0]) + "|" + toInt(r[1]));
			if (s != null) {
				s.openIndentId = toInt(r[2]);
			}
		}
		for (Stat s : m.values()) {
			s.avgDailyUse = (double) s.outward / cfg.windowDays;
			int available = s.usable + s.incoming;
			s.daysLeft = s.avgDailyUse > 0 ? (int) Math.floor(available / s.avgDailyUse) : null;
			boolean below = s.threshold != null && s.usable < s.threshold;
			if (s.daysLeft != null && s.daysLeft <= cfg.criticalDays) {
				s.severity = "CRITICAL";
			} else if (s.daysLeft != null && s.daysLeft <= cfg.warningDays) {
				s.severity = "WARNING";
			} else if (s.daysLeft != null && s.daysLeft <= cfg.alertDays) {
				s.severity = "WATCH";
			} else if (below) {
				// below threshold without a near run-out: out of stock with nothing coming is critical
				s.severity = available <= 0 ? "CRITICAL" : "WATCH";
			}
			s.suggestedQty = (int) Math.max(0, Math.ceil(cfg.coverDays * s.avgDailyUse - s.usable - s.incoming));
			if (s.suggestedQty == 0 && below) {
				s.suggestedQty = Math.max(0, s.threshold - s.usable - s.incoming);
			}
		}
		return m;
	}

	/** A transfer line is still on the way while no receipt line is booked against it. */
	private static final String NOT_RECEIVED = "AND NOT EXISTS (SELECT 1 FROM t_inventory_movement_line rl "
			+ "JOIN t_inventory_movement rm ON rm.MovementID = rl.MovementID AND rm.MovementType = 'RECEIPT' "
			+ "AND (rm.Deleted IS NULL OR rm.Deleted = 0) WHERE rl.AgainstMovementLineID = l.MovementLineID "
			+ "AND (rl.Deleted IS NULL OR rl.Deleted = 0))";

	private static Stat stat(Map<String, Stat> m, Object[] r) {
		return m.computeIfAbsent(toInt(r[0]) + "|" + toInt(r[1]), k -> {
			Stat s = new Stat();
			s.facilityId = toInt(r[0]);
			s.itemId = toInt(r[1]);
			return s;
		});
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> rows(String sql, Collection<Integer> stores, Date since) {
		Query q = em.createNativeQuery(sql).setParameter("s", stores);
		if (since != null) {
			q.setParameter("since", since);
		}
		return q.getResultList();
	}

	/** itemID -> [name, uom]. */
	private Map<Integer, String[]> itemInfo(Collection<Integer> itemIds) {
		Map<Integer, String[]> out = new HashMap<>();
		if (itemIds.isEmpty()) {
			return out;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rs = em.createNativeQuery("SELECT i.ItemID, TRIM(i.ItemName), u.UOMName FROM m_item i "
				+ "LEFT JOIN m_uom u ON u.UOMID = i.UOMID WHERE i.ItemID IN (:ids)").setParameter("ids", itemIds)
				.getResultList();
		for (Object[] r : rs) {
			out.put(toInt(r[0]), new String[] { (String) r[1], (String) r[2] });
		}
		return out;
	}

	/** facilityID -> [storeName, parentFacilityID, parentName]. */
	private Map<Integer, Object[]> storeInfo(Collection<Integer> ids) {
		Map<Integer, Object[]> out = new HashMap<>();
		if (ids.isEmpty()) {
			return out;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rs = em.createNativeQuery("SELECT f.FacilityID, f.FacilityName, f.ParentFacilityID, p.FacilityName "
				+ "FROM m_facility f LEFT JOIN m_facility p ON p.FacilityID = f.ParentFacilityID WHERE f.FacilityID IN (:ids)")
				.setParameter("ids", ids).getResultList();
		for (Object[] r : rs) {
			out.put(toInt(r[0]), new Object[] { r[1], toInt(r[2]), r[3] });
		}
		return out;
	}

	/* ============================== 1. daysOfStock ============================== */

	@Transactional(readOnly = true)
	public Map<String, Object> daysOfStock(StockContext ctx, JsonObject body) {
		Integer serviceId = serviceId(body);
		Settings cfg = settings(serviceId);
		Map<Integer, Store> scope = stores(ctx, serviceId, body);
		List<Stat> list = runningOut(scope.keySet(), cfg);
		Set<String> wanted = new HashSet<>();
		for (String s : strings(body, "severity")) {
			wanted.add(s.trim().toUpperCase(Locale.ROOT));
		}
		if (!wanted.isEmpty()) {
			list.removeIf(s -> !wanted.contains(s.severity));
		}
		int pageNo = StockSupport.pageNo(body);
		int pageSize = Math.min(MAX_PAGE, StockSupport.pageSize(body));
		List<Stat> page = page(list, pageNo, pageSize);
		Set<Integer> items = new HashSet<>();
		Set<Integer> facs = new HashSet<>();
		page.forEach(s -> {
			items.add(s.itemId);
			facs.add(s.facilityId);
		});
		Map<Integer, String[]> itemInfo = itemInfo(items);
		Map<Integer, Object[]> storeInfo = storeInfo(facs);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Stat s : page) {
			Object[] st = storeInfo.getOrDefault(s.facilityId, new Object[3]);
			String[] it = itemInfo.getOrDefault(s.itemId, new String[2]);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("facilityID", s.facilityId);
			m.put("storeName", st[0]);
			m.put("itemID", s.itemId);
			m.put("itemName", it[0]);
			m.put("uom", it[1]);
			m.put("usableStock", s.usable);
			m.put("incoming", s.incoming);
			m.put("avgDailyUse", round1(s.avgDailyUse));
			m.put("daysLeft", s.daysLeft);
			m.put("threshold", s.threshold);
			m.put("severity", s.severity);
			m.put("packSize", null); // m_item has no pack size yet: no rounding (spec open question)
			m.put("suggestedQty", s.suggestedQty);
			m.put("openIndentId", s.openIndentId);
			m.put("toFacilityID", st[1]);
			m.put("toStoreName", st[2]);
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("totalRecords", list.size());
		res.put("windowDays", cfg.windowDays);
		res.put("coverDays", cfg.coverDays);
		res.put("rows", rows);
		return res;
	}

	/** Items shown: days left at or below the alert days, or stock below threshold; fewest days first. */
	private List<Stat> runningOut(Collection<Integer> stores, Settings cfg) {
		List<Stat> list = new ArrayList<>();
		for (Stat s : stats(stores, cfg).values()) {
			boolean below = s.threshold != null && s.usable < s.threshold;
			boolean soon = s.daysLeft != null && s.daysLeft <= cfg.alertDays;
			if (soon || below) {
				list.add(s);
			}
		}
		list.sort(Comparator.comparing((Stat s) -> s.daysLeft, Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(s -> s.facilityId).thenComparing(s -> s.itemId));
		return list;
	}

	/* ============================== 2. rebalance (v1.1: against indents) ============================== */

	/**
	 * Indent lines waiting on the stores in scope that can be filled from a batch about to expire in the
	 * approver's store (first expiry, first out). A lower store gets stock only through an indent, so only
	 * open indents create a suggestion; consumption is not used here.
	 */
	@Transactional(readOnly = true)
	public Map<String, Object> rebalance(StockContext ctx, JsonObject body) {
		Integer serviceId = serviceId(body);
		Settings cfg = settings(serviceId);
		Integer within = integer(body, "expiryWithinDays");
		if (within != null && within > 0) {
			cfg.expiryWithinDays = within;
		}
		Map<Integer, Store> scope = stores(ctx, serviceId, body);
		List<Map<String, Object>> list = sendFirst(scope.keySet(), cfg);
		int pageNo = StockSupport.pageNo(body);
		int pageSize = Math.min(MAX_PAGE, StockSupport.pageSize(body));
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("totalRecords", list.size());
		res.put("expiryWithinDays", cfg.expiryWithinDays);
		res.put("rows", page(list, pageNo, pageSize));
		return res;
	}

	/** Open indent header statuses; Submitted / Hold use the requested qty, the others the approved qty. */
	private static final String OPEN_INDENT = "'Submitted', 'Hold', 'Approved', 'Partially Approved'";

	/** One open indent line: [indentId, number, status, date, from (raising store), to (approver), itemId, pendingQty]. */
	private List<Object[]> openIndentLines(Collection<Integer> approverStores) {
		List<Object[]> out = new ArrayList<>();
		if (approverStores.isEmpty()) {
			return out;
		}
		// pendingQty = approved (requested while Submitted / Hold) - qty on transfers against the indent
		// for the item that are not cancelled (in transit counts as sent)
		for (Object[] r : rows("SELECT r.IndentID, r.IndentNumber, r.Status, r.IndentDate, r.FromFacilityID, "
				+ "r.ToFacilityID, i.ItemID, SUM(CASE WHEN r.Status IN ('Submitted', 'Hold') THEN i.RequestedQty "
				+ "ELSE COALESCE(i.ApprovedQty, 0) END) FROM t_indent_request r JOIN t_indent_item i ON i.IndentID = "
				+ "r.IndentID AND i.Deleted = 0 AND i.ItemID IS NOT NULL AND i.Status NOT IN ('Rejected', 'Cancelled') "
				+ "WHERE r.Deleted = 0 AND r.ToFacilityID IN (:s) AND r.Status IN (" + OPEN_INDENT + ") "
				+ "GROUP BY r.IndentID, r.IndentNumber, r.Status, r.IndentDate, r.FromFacilityID, r.ToFacilityID, "
				+ "i.ItemID ORDER BY r.IndentDate, r.IndentID, i.ItemID", approverStores, null)) {
			out.add(new Object[] { toInt(r[0]), r[1], r[2], r[3], toInt(r[4]), toInt(r[5]), toInt(r[6]),
					toIntOrZero(r[7]) });
		}
		if (out.isEmpty()) {
			return out;
		}
		Set<Integer> indentIds = new HashSet<>();
		out.forEach(o -> indentIds.add((Integer) o[0]));
		Map<String, Integer> sent = new HashMap<>();
		for (Object[] r : rows("SELECT m.AgainstIndentID, l.ItemID, SUM(l.TransferredQuantity) FROM t_inventory_movement m "
				+ "JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID AND (l.Deleted IS NULL OR l.Deleted = 0) "
				+ "WHERE m.MovementType = 'TRANSFER' AND m.Status <> 'Cancelled' AND (m.Deleted IS NULL OR m.Deleted = 0) "
				+ "AND m.AgainstIndentID IN (:s) GROUP BY m.AgainstIndentID, l.ItemID", indentIds, null)) {
			sent.put(toInt(r[0]) + "|" + toInt(r[1]), toIntOrZero(r[2]));
		}
		List<Object[]> open = new ArrayList<>();
		for (Object[] o : out) {
			int pending = (Integer) o[7] - sent.getOrDefault(o[0] + "|" + o[6], 0);
			if (pending > 0) {
				o[7] = pending;
				open.add(o);
			}
		}
		return open;
	}

	/** Batch of an item in a store: [batchID, batchNo, expiry, qty, unitCost]; not expired, qty above 0. */
	static final class Batch {
		Integer batchId;
		Integer facilityId;
		Integer itemId;
		String batchNo;
		Object expiry;
		LocalDate expiryDate;
		int qty;
		BigDecimal unitCost;
	}

	/** Not-expired batches with stock expiring within the horizon, soonest first; batches in a pending transfer left out. */
	private List<Batch> expiringBatches(Collection<Integer> stores, int withinDays, boolean skipMoving) {
		List<Batch> out = new ArrayList<>();
		if (stores.isEmpty()) {
			return out;
		}
		Date horizon = Date.valueOf(LocalDate.now().plusDays(withinDays));
		@SuppressWarnings("unchecked")
		List<Object[]> batches = em.createNativeQuery("SELECT e.FacilityID, e.ItemID, e.BatchNo, e.ExpiryDate, "
				+ "MIN(e.ItemStockEntryID), SUM(e.QuantityInHand), SUM(e.TotalCostPrice), SUM(e.Quantity) "
				+ "FROM t_itemstockentry e WHERE e.FacilityID IN (:s) AND (e.Deleted IS NULL OR e.Deleted = 0) "
				+ "AND e.QuantityInHand > 0 AND e.ExpiryDate >= CURDATE() AND e.ExpiryDate <= :h "
				+ "GROUP BY e.FacilityID, e.ItemID, e.BatchNo, e.ExpiryDate "
				+ "ORDER BY e.ExpiryDate, MIN(e.ItemStockEntryID)")
				.setParameter("s", stores).setParameter("h", horizon).getResultList();
		Set<String> moving = new HashSet<>();
		if (skipMoving && !batches.isEmpty()) {
			for (Object[] r : rows("SELECT m.FromFacilityID, l.ItemID, l.BatchNo FROM t_inventory_movement m "
					+ "JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID AND (l.Deleted IS NULL OR l.Deleted = 0) "
					+ "WHERE m.MovementType = 'TRANSFER' AND m.Status IN ('In Transit', 'Partially Received') "
					+ "AND (m.Deleted IS NULL OR m.Deleted = 0) AND m.FromFacilityID IN (:s) " + NOT_RECEIVED,
					stores, null)) {
				moving.add(toInt(r[0]) + "|" + toInt(r[1]) + "|" + norm((String) r[2]));
			}
		}
		for (Object[] b : batches) {
			if (moving.contains(toInt(b[0]) + "|" + toInt(b[1]) + "|" + norm((String) b[2]))) {
				continue;
			}
			Batch x = new Batch();
			x.facilityId = toInt(b[0]);
			x.itemId = toInt(b[1]);
			x.batchNo = (String) b[2];
			x.expiry = b[3];
			x.expiryDate = StockSupport.toDate(b[3]).toLocalDate();
			x.batchId = toInt(b[4]);
			x.qty = toIntOrZero(b[5]);
			BigDecimal cost = StockSupport.unitCostOf(b[6], b[7]);
			x.unitCost = cost == null ? null : cost.setScale(2, RoundingMode.HALF_UP);
			out.add(x);
		}
		return out;
	}

	/** Endpoint 2 rows: each open indent line filled from the approver's soonest-expiring batches, one row per batch. */
	private List<Map<String, Object>> sendFirst(Collection<Integer> stores, Settings cfg) {
		List<Map<String, Object>> out = new ArrayList<>();
		List<Object[]> lines = openIndentLines(stores);
		if (lines.isEmpty()) {
			return out;
		}
		Set<Integer> approvers = new HashSet<>();
		lines.forEach(l -> approvers.add((Integer) l[5]));
		Map<String, List<Batch>> byStoreItem = new LinkedHashMap<>();
		for (Batch b : expiringBatches(approvers, cfg.expiryWithinDays, true)) {
			byStoreItem.computeIfAbsent(b.facilityId + "|" + b.itemId, k -> new ArrayList<>()).add(b);
		}
		if (byStoreItem.isEmpty()) {
			return out;
		}
		LocalDate today = LocalDate.now();
		Map<Integer, Integer> left = new HashMap<>(); // batch qty not yet suggested to an older indent
		List<Object[]> picks = new ArrayList<>();
		Set<Integer> items = new HashSet<>();
		Set<Integer> facs = new HashSet<>();
		for (Object[] l : lines) { // oldest indent first
			List<Batch> batches = byStoreItem.get(l[5] + "|" + l[6]);
			if (batches == null) {
				continue;
			}
			int pending = (Integer) l[7];
			for (Batch b : batches) {
				if (pending <= 0) {
					break;
				}
				int avail = left.getOrDefault(b.batchId, b.qty);
				int qty = Math.min(pending, avail);
				if (qty < cfg.minTransferQty) {
					continue;
				}
				picks.add(new Object[] { l, b, pending, qty });
				left.put(b.batchId, avail - qty);
				pending -= qty;
				items.add(b.itemId);
				facs.add((Integer) l[4]);
				facs.add((Integer) l[5]);
			}
		}
		Map<Integer, String[]> itemInfo = itemInfo(items);
		Map<Integer, Object[]> storeInfo = storeInfo(facs);
		for (Object[] p : picks) {
			Object[] l = (Object[]) p[0];
			Batch b = (Batch) p[1];
			int qty = (Integer) p[3];
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("indentId", l[0]);
			m.put("indentNumber", l[1]);
			m.put("indentStatus", l[2]);
			m.put("indentDate", StockSupport.dateStr(l[3]));
			m.put("fromFacilityID", l[5]); // the approver's store sends
			m.put("fromStoreName", storeInfo.getOrDefault((Integer) l[5], new Object[3])[0]);
			m.put("toFacilityID", l[4]); // the store that raised the indent
			m.put("toStoreName", storeInfo.getOrDefault((Integer) l[4], new Object[3])[0]);
			m.put("itemID", b.itemId);
			m.put("itemName", itemInfo.getOrDefault(b.itemId, new String[2])[0]);
			m.put("pendingQty", p[2]);
			m.put("batchID", b.batchId);
			m.put("batchNo", b.batchNo);
			m.put("expiryDate", StockSupport.dateStr(b.expiry));
			m.put("daysToExpiry", (int) ChronoUnit.DAYS.between(today, b.expiryDate));
			m.put("batchQty", b.qty);
			m.put("suggestedQty", qty);
			m.put("unitCost", b.unitCost);
			m.put("valueSaved", b.unitCost == null ? null
					: b.unitCost.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP));
			out.add(m);
		}
		out.sort(Comparator.comparing((Map<String, Object> m) -> (Integer) m.get("daysToExpiry"))
				.thenComparing(m -> (String) m.get("indentDate"), Comparator.nullsLast(Comparator.naturalOrder()))
				.thenComparing(m -> (Integer) m.get("indentId")));
		return out;
	}

	/* ============================== 5. expiringStock (v1.1) ============================== */

	/** The admin's batches expiring within withinDays (default 90), soonest first; onIndent when Endpoint 2 sends it. */
	@Transactional(readOnly = true)
	public Map<String, Object> expiringStock(StockContext ctx, JsonObject body) {
		Integer serviceId = serviceId(body);
		Settings cfg = settings(serviceId);
		Integer within = integer(body, "withinDays");
		int withinDays = within != null && within > 0 ? within : cfg.expiryWithinDays;
		Map<Integer, Store> scope = stores(ctx, serviceId, body);
		List<Map<String, Object>> list = expiringRows(scope.keySet(), cfg, withinDays, null);
		int pageNo = StockSupport.pageNo(body);
		int pageSize = Math.min(MAX_PAGE, StockSupport.pageSize(body));
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("totalRecords", list.size());
		res.put("withinDays", withinDays);
		res.put("rows", page(list, pageNo, pageSize));
		return res;
	}

	private List<Map<String, Object>> expiringRows(Collection<Integer> stores, Settings cfg, int withinDays,
			List<Map<String, Object>> sendFirstRows) {
		List<Map<String, Object>> out = new ArrayList<>();
		List<Batch> batches = expiringBatches(stores, withinDays, false);
		if (batches.isEmpty()) {
			return out;
		}
		Set<Integer> onIndent = new HashSet<>();
		(sendFirstRows != null ? sendFirstRows : sendFirst(stores, cfg)).forEach(r -> onIndent.add((Integer) r.get("batchID")));
		Set<Integer> items = new HashSet<>();
		Set<Integer> facs = new HashSet<>();
		batches.forEach(b -> {
			items.add(b.itemId);
			facs.add(b.facilityId);
		});
		Map<Integer, String[]> itemInfo = itemInfo(items);
		Map<Integer, Object[]> storeInfo = storeInfo(facs);
		LocalDate today = LocalDate.now();
		for (Batch b : batches) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("facilityID", b.facilityId);
			m.put("storeName", storeInfo.getOrDefault(b.facilityId, new Object[3])[0]);
			m.put("itemID", b.itemId);
			m.put("itemName", itemInfo.getOrDefault(b.itemId, new String[2])[0]);
			m.put("batchID", b.batchId);
			m.put("batchNo", b.batchNo);
			m.put("expiryDate", StockSupport.dateStr(b.expiry));
			m.put("daysToExpiry", (int) ChronoUnit.DAYS.between(today, b.expiryDate));
			m.put("qty", b.qty);
			m.put("unitCost", b.unitCost);
			m.put("value", b.unitCost == null ? null
					: b.unitCost.multiply(BigDecimal.valueOf(b.qty)).setScale(2, RoundingMode.HALF_UP));
			m.put("onIndent", onIndent.contains(b.batchId));
			out.add(m);
		}
		return out;
	}

	/* ============================== 3. myTasks ============================== */

	@Transactional(readOnly = true)
	public Map<String, Object> myTasks(StockContext ctx, JsonObject body) {
		Integer serviceId = serviceId(body);
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("tasks", tasks(ctx, serviceId, body));
		return res;
	}

	private List<Map<String, Object>> tasks(StockContext ctx, Integer serviceId, JsonObject body) {
		Settings cfg = settings(serviceId);
		Map<Integer, Store> scope = stores(ctx, serviceId, body);
		List<Map<String, Object>> tasks = new ArrayList<>();
		if (scope.isEmpty()) {
			return tasks;
		}
		Set<Integer> own = ownStores(ctx, scope).keySet();
		boolean canApprove = ctx.level != null && !StockContext.BLOCK.equals(ctx.level);

		if (canApprove && !own.isEmpty()) {
			idsTask(tasks, "INDENT_APPROVAL", "APPROVE_INDENT", "SELECT r.IndentID, DATEDIFF(CURDATE(), "
					+ "DATE(COALESCE(r.SubmittedDate, r.CreatedDate))) FROM t_indent_request r WHERE r.Deleted = 0 "
					+ "AND r.ToFacilityID IN (:s) AND r.Status IN ('Submitted', 'Hold')", own, cfg.oldTaskDays);
		}
		List<Stat> runningOut = runningOut(scope.keySet(), cfg);
		List<Integer> risk = new ArrayList<>();
		boolean critical = false;
		for (Stat s : runningOut) {
			if (s.openIndentId == null && ("CRITICAL".equals(s.severity) || "WARNING".equals(s.severity))) {
				risk.add(s.itemId);
				critical |= "CRITICAL".equals(s.severity);
			}
		}
		if (!risk.isEmpty()) {
			tasks.add(task("STOCK_OUT_RISK", critical ? "HIGH" : "MEDIUM", risk.size(), null, "RAISE_INDENT",
					new ArrayList<>(new LinkedHashSet<>(risk))));
		}
		if (!own.isEmpty()) {
			idsTask(tasks, "TRANSFER_RECEIPT", "RECEIPT", "SELECT m.MovementID, DATEDIFF(CURDATE(), m.MovementDate) "
					+ "FROM t_inventory_movement m WHERE m.MovementType = 'TRANSFER' AND m.Status IN ('In Transit', "
					+ "'Partially Received') AND (m.Deleted IS NULL OR m.Deleted = 0) AND m.ToFacilityID IN (:s)", own,
					cfg.oldTaskDays);
		}
		@SuppressWarnings("unchecked")
		List<Object[]> expired = em.createNativeQuery("SELECT e.ItemStockEntryID, DATEDIFF(CURDATE(), e.ExpiryDate) "
				+ "FROM t_itemstockentry e WHERE e.FacilityID IN (:s) AND (e.Deleted IS NULL OR e.Deleted = 0) "
				+ "AND e.QuantityInHand > 0 AND e.ExpiryDate < CURDATE()").setParameter("s", scope.keySet()).getResultList();
		if (!expired.isEmpty()) {
			tasks.add(task("EXPIRED_STOCK", "HIGH", expired.size(), maxDays(expired), "STOCK_ADJUSTMENT", ids(expired)));
		}
		// v1.1: indents that a soon-expiring batch can fill (approvers only), and expiring batches no indent asks for
		List<Map<String, Object>> sendFirst = sendFirst(scope.keySet(), cfg);
		if (canApprove && !sendFirst.isEmpty()) {
			Set<Integer> indentIds = new LinkedHashSet<>();
			boolean soon = false;
			for (Map<String, Object> r : sendFirst) {
				indentIds.add((Integer) r.get("indentId"));
				soon |= (Integer) r.get("daysToExpiry") <= cfg.expiringSoonDays;
			}
			tasks.add(task("EXPIRY_REBALANCE", soon ? "HIGH" : "MEDIUM", indentIds.size(), null, "APPROVE_INDENT",
					new ArrayList<>(indentIds)));
		}
		int expiringSoon = 0;
		for (Map<String, Object> r : expiringRows(scope.keySet(), cfg, cfg.expiringSoonDays, sendFirst)) {
			if (!Boolean.TRUE.equals(r.get("onIndent"))) {
				expiringSoon++;
			}
		}
		if (expiringSoon > 0) {
			tasks.add(task("EXPIRING_SOON", "MEDIUM", expiringSoon, null, null, null));
		}
		if (!own.isEmpty() && tableExists("t_stock_discrepancy")) {
			idsTask(tasks, "DISCREPANCY_OPEN", "DISCREPANCY", "SELECT d.DiscrepancyID, DATEDIFF(CURDATE(), "
					+ "DATE(d.CreatedDate)) FROM t_stock_discrepancy d WHERE d.SenderFacilityID IN (:s) "
					+ "AND d.Status <> 'Closed'", own, null);
		}
		if (canApprove && !own.isEmpty() && tableExists("t_local_purchase")) {
			idsTask(tasks, "LOCAL_PURCHASE_APPROVAL", "LOCAL_PURCHASE_APPROVAL", "SELECT lp.LocalPurchaseID, "
					+ "DATEDIFF(CURDATE(), DATE(lp.CreatedDate)) FROM t_local_purchase lp WHERE lp.Deleted = 0 "
					+ "AND lp.ApproverFacilityID IN (:s) AND UPPER(lp.ApprovalStatus) = 'PENDING'", own, null);
		}
		if (!own.isEmpty() && !StockContext.NATIONAL.equals(ctx.level)) { // National raises no indents
			@SuppressWarnings("unchecked")
			List<Object[]> drafts = em.createNativeQuery("SELECT r.IndentID, DATEDIFF(CURDATE(), DATE(r.CreatedDate)) "
					+ "FROM t_indent_request r WHERE r.Deleted = 0 AND r.FromFacilityID IN (:s) AND r.Status = 'Draft' "
					+ "AND r.CreatedDate <= :d").setParameter("s", own)
					.setParameter("d", java.sql.Timestamp.valueOf(LocalDate.now().minusDays(cfg.draftIndentDays).atTime(23, 59, 59)))
					.getResultList();
			if (!drafts.isEmpty()) {
				tasks.add(task("DRAFT_INDENT", "LOW", drafts.size(), maxDays(drafts), "MY_INDENTS", ids(drafts)));
			}
		}
		Map<String, Integer> rank = Map.of("HIGH", 0, "MEDIUM", 1, "LOW", 2);
		tasks.sort(Comparator.comparing((Map<String, Object> t) -> rank.get((String) t.get("priority")))
				.thenComparing(t -> (Integer) t.get("oldestDays"), Comparator.nullsLast(Comparator.reverseOrder())));
		return tasks;
	}

	/** Count task from [id, ageDays] rows; HIGH when the oldest is at least highAfterDays (when given), else MEDIUM. */
	private void idsTask(List<Map<String, Object>> tasks, String type, String screen, String sql, Collection<Integer> stores,
			Integer highAfterDays) {
		@SuppressWarnings("unchecked")
		List<Object[]> rs = em.createNativeQuery(sql).setParameter("s", stores).getResultList();
		if (rs.isEmpty()) {
			return;
		}
		Integer oldest = maxDays(rs);
		String priority = highAfterDays != null && oldest != null && oldest >= highAfterDays ? "HIGH" : "MEDIUM";
		tasks.add(task(type, priority, rs.size(), oldest, screen, ids(rs)));
	}

	/** A task: type code, priority, count, oldest age in days and where to go; no text (the UI words it). */
	private static Map<String, Object> task(String type, String priority, int count, Integer oldestDays, String screen,
			List<Integer> ids) {
		Map<String, Object> t = new LinkedHashMap<>();
		t.put("type", type);
		t.put("priority", priority);
		t.put("count", count);
		t.put("oldestDays", oldestDays);
		Map<String, Object> target = null;
		if (screen != null) {
			target = new LinkedHashMap<>();
			target.put("screen", screen);
			target.put("ids", ids == null ? List.of() : ids.size() > MAX_PAGE ? ids.subList(0, MAX_PAGE) : ids);
		}
		t.put("target", target);
		return t;
	}

	private static List<Integer> ids(List<Object[]> rs) {
		List<Integer> ids = new ArrayList<>();
		rs.forEach(r -> ids.add(toInt(r[0])));
		return ids;
	}

	private static Integer maxDays(List<Object[]> rs) {
		Integer max = null;
		for (Object[] r : rs) {
			Integer d = toInt(r[1]);
			if (d != null && (max == null || d > max)) {
				max = d;
			}
		}
		return max;
	}

	/* ============================== 4. summary ============================== */

	@Transactional(readOnly = true)
	public Map<String, Object> summary(StockContext ctx, JsonObject body) {
		Integer serviceId = serviceId(body);
		Settings cfg = settings(serviceId);
		Map<Integer, Store> scope = stores(ctx, serviceId, body);
		int runningOut7 = 0;
		for (Stat s : runningOut(scope.keySet(), cfg)) {
			if (s.openIndentId == null && s.daysLeft != null && s.daysLeft <= cfg.warningDays) {
				runningOut7++;
			}
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("tasksToday", tasks(ctx, serviceId, body).size());
		res.put("itemsRunningOut7Days", runningOut7);
		res.put("expirySavedThisMonth", expirySavedThisMonth(scope.keySet()));
		return res;
	}

	/** Received this month on transfer lines made from a rebalance suggestion: received qty x unit cost; null without SuggestionRef. */
	private BigDecimal expirySavedThisMonth(Collection<Integer> stores) {
		if (stores.isEmpty() || !columnExists("t_inventory_movement_line", "SuggestionRef")) {
			return null;
		}
		LocalDate first = LocalDate.now().withDayOfMonth(1);
		Object v = em.createNativeQuery("SELECT SUM(rl.ActualQuantity * l.UnitCost) FROM t_inventory_movement_line l "
				+ "JOIN t_inventory_movement m ON m.MovementID = l.MovementID AND m.MovementType = 'TRANSFER' "
				+ "JOIN t_inventory_movement_line rl ON rl.AgainstMovementLineID = l.MovementLineID "
				+ "AND (rl.Deleted IS NULL OR rl.Deleted = 0) JOIN t_inventory_movement r ON r.MovementID = rl.MovementID "
				+ "AND r.MovementType = 'RECEIPT' AND (r.Deleted IS NULL OR r.Deleted = 0) "
				+ "WHERE l.SuggestionRef IS NOT NULL AND (m.FromFacilityID IN (:s) OR m.ToFacilityID IN (:s)) "
				+ "AND r.MovementDate >= :f AND r.MovementDate < :t").setParameter("s", stores)
				.setParameter("f", Date.valueOf(first)).setParameter("t", Date.valueOf(first.plusMonths(1)))
				.getSingleResult();
		return v == null ? BigDecimal.ZERO.setScale(2) : new BigDecimal(v.toString()).setScale(2, RoundingMode.HALF_UP);
	}

	/* ============================== helpers ============================== */

	private static Integer serviceId(JsonObject body) {
		Integer s = integer(body, "serviceID");
		if (s == null) {
			throw StockException.invalid("serviceID is required");
		}
		return s;
	}

	private static <T> List<T> page(List<T> list, int pageNo, int pageSize) {
		int from = Math.min(list.size(), Math.max(0, (pageNo - 1) * pageSize));
		return new ArrayList<>(list.subList(from, Math.min(list.size(), from + pageSize)));
	}

	private static List<Integer> ints(JsonObject body, String key) {
		List<Integer> out = new ArrayList<>();
		if (body != null && body.has(key) && body.get(key).isJsonArray()) {
			for (JsonElement e : body.getAsJsonArray(key)) {
				if (!e.isJsonNull()) {
					out.add(e.getAsInt());
				}
			}
		}
		return out;
	}

	private static List<String> strings(JsonObject body, String key) {
		List<String> out = new ArrayList<>();
		if (body != null && body.has(key)) {
			if (body.get(key).isJsonArray()) {
				JsonArray a = body.getAsJsonArray(key);
				a.forEach(e -> {
					if (!e.isJsonNull()) {
						out.add(e.getAsString());
					}
				});
			} else if (!body.get(key).isJsonNull()) {
				out.add(body.get(key).getAsString());
			}
		}
		return out;
	}

	private static String norm(String batchNo) {
		return batchNo == null ? "" : batchNo.trim().toLowerCase(Locale.ROOT);
	}

	private static Double round1(double v) {
		return Math.round(v * 10.0) / 10.0;
	}

	private boolean tableExists(String table) {
		return ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = "
				+ "DATABASE() AND TABLE_NAME = :t").setParameter("t", table).getSingleResult()).intValue() > 0;
	}

	private boolean columnExists(String table, String column) {
		return ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = "
				+ "DATABASE() AND TABLE_NAME = :t AND COLUMN_NAME = :c").setParameter("t", table).setParameter("c", column)
				.getSingleResult()).intValue() > 0;
	}
}
