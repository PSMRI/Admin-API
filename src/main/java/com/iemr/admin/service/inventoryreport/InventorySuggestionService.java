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
 * <li>rebalance: expiring batches matched with a store that will use them in time;</li>
 * <li>myTasks: what the admin should act on today;</li>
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
		int transitDays = 7;
		int minTransferQty = 10;
		int rebalanceTargetDays = 30;
		int oldTaskDays = 3;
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
		s.transitDays = setting(serviceId, "transitDays", s.transitDays);
		s.minTransferQty = setting(serviceId, "minTransferQty", s.minTransferQty);
		s.rebalanceTargetDays = setting(serviceId, "rebalanceTargetDays", s.rebalanceTargetDays);
		s.oldTaskDays = setting(serviceId, "oldTaskDays", s.oldTaskDays);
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

	/* ============================== 2. rebalance ============================== */

	@Transactional(readOnly = true)
	public Map<String, Object> rebalance(StockContext ctx, JsonObject body) {
		Integer serviceId = serviceId(body);
		Settings cfg = settings(serviceId);
		Integer within = integer(body, "expiryWithinDays");
		if (within != null && within > 0) {
			cfg.expiryWithinDays = within;
		}
		Map<Integer, Store> scope = stores(ctx, serviceId, body);
		List<Map<String, Object>> list = suggestTransfers(scope, cfg);
		int pageNo = StockSupport.pageNo(body);
		int pageSize = Math.min(MAX_PAGE, StockSupport.pageSize(body));
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("totalRecords", list.size());
		res.put("expiryWithinDays", cfg.expiryWithinDays);
		res.put("rows", page(list, pageNo, pageSize));
		return res;
	}

	private List<Map<String, Object>> suggestTransfers(Map<Integer, Store> scope, Settings cfg) {
		List<Map<String, Object>> out = new ArrayList<>();
		if (scope.isEmpty()) {
			return out;
		}
		Map<String, Stat> stats = stats(scope.keySet(), cfg);
		LocalDate today = LocalDate.now();
		Date horizon = Date.valueOf(today.plusDays(cfg.expiryWithinDays));
		@SuppressWarnings("unchecked")
		List<Object[]> batches = em.createNativeQuery("SELECT e.FacilityID, e.ItemID, e.BatchNo, e.ExpiryDate, "
				+ "MIN(e.ItemStockEntryID), SUM(e.QuantityInHand), SUM(e.TotalCostPrice), SUM(e.Quantity) "
				+ "FROM t_itemstockentry e WHERE e.FacilityID IN (:s) AND (e.Deleted IS NULL OR e.Deleted = 0) "
				+ "AND e.QuantityInHand > 0 AND e.ExpiryDate >= CURDATE() AND e.ExpiryDate <= :h "
				+ "GROUP BY e.FacilityID, e.ItemID, e.BatchNo, e.ExpiryDate ORDER BY e.ExpiryDate, e.FacilityID, e.ItemID")
				.setParameter("s", scope.keySet()).setParameter("h", horizon).getResultList();
		if (batches.isEmpty()) {
			return out;
		}
		// batches already on the way in a pending transfer are not suggested again
		Set<String> moving = new HashSet<>();
		for (Object[] r : rows("SELECT m.FromFacilityID, l.ItemID, l.BatchNo FROM t_inventory_movement m "
				+ "JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID AND (l.Deleted IS NULL OR l.Deleted = 0) "
				+ "WHERE m.MovementType = 'TRANSFER' AND m.Status IN ('In Transit', 'Partially Received') "
				+ "AND (m.Deleted IS NULL OR m.Deleted = 0) AND m.FromFacilityID IN (:s) " + NOT_RECEIVED,
				scope.keySet(), null)) {
			moving.add(toInt(r[0]) + "|" + toInt(r[1]) + "|" + norm((String) r[2]));
		}
		Map<String, Integer> earlierQty = new HashMap<>(); // stock of the same store + item expiring earlier
		Map<String, Integer> allocated = new HashMap<>(); // suggested into a target store + item so far
		Set<Integer> items = new HashSet<>();
		Set<Integer> facs = new HashSet<>(scope.keySet());
		List<Object[]> picks = new ArrayList<>();
		for (Object[] b : batches) {
			Integer src = toInt(b[0]);
			Integer itemId = toInt(b[1]);
			String batchNo = (String) b[2];
			LocalDate expiry = StockSupport.toDate(b[3]).toLocalDate();
			int qty = toIntOrZero(b[5]);
			String srcKey = src + "|" + itemId;
			int before = earlierQty.getOrDefault(srcKey, 0);
			earlierQty.put(srcKey, before + qty);
			if (moving.contains(srcKey + "|" + norm(batchNo))) {
				continue;
			}
			int daysToExpiry = (int) ChronoUnit.DAYS.between(today, expiry);
			Stat srcStat = stats.get(srcKey);
			double srcUse = srcStat == null ? 0 : srcStat.avgDailyUse;
			// what the store uses before expiry goes to the earlier-expiring stock first (FEFO)
			double usedFromBatch = Math.max(0, srcUse * daysToExpiry - before);
			int surplus = (int) Math.floor(qty - usedFromBatch);
			if (surplus < cfg.minTransferQty || daysToExpiry - cfg.transitDays <= 0) {
				continue;
			}
			Store from = scope.get(src);
			List<Stat> targets = new ArrayList<>();
			for (Store to : scope.values()) {
				if (to.id.equals(src) || !canTransfer(from, to)) {
					continue;
				}
				Stat t = stats.get(to.id + "|" + itemId);
				if (t == null || t.avgDailyUse <= 0) {
					continue;
				}
				int extra = allocated.getOrDefault(to.id + "|" + itemId, 0);
				Integer daysLeft = (int) Math.floor((t.usable + t.incoming + extra) / t.avgDailyUse);
				boolean below = t.threshold != null && t.usable + extra < t.threshold;
				if (daysLeft <= cfg.rebalanceTargetDays || below) {
					targets.add(t);
				}
			}
			targets.sort(Comparator.comparing((Stat t) -> (t.usable + t.incoming
					+ allocated.getOrDefault(t.facilityId + "|" + itemId, 0)) / t.avgDailyUse));
			BigDecimal cost = StockSupport.unitCostOf(b[6], b[7]);
			BigDecimal unitCost = cost == null ? null : cost.setScale(2, RoundingMode.HALF_UP);
			for (Stat t : targets) {
				if (surplus < cfg.minTransferQty) {
					break;
				}
				String tKey = t.facilityId + "|" + itemId;
				int extra = allocated.getOrDefault(tKey, 0);
				int need = (int) Math.ceil(t.avgDailyUse * Math.min(cfg.coverDays, daysToExpiry - cfg.transitDays))
						- t.usable - t.incoming - extra;
				int move = Math.min(surplus, need);
				if (move < cfg.minTransferQty) {
					continue;
				}
				surplus -= move;
				allocated.put(tKey, extra + move);
				items.add(itemId);
				picks.add(new Object[] { b, t, move, unitCost, daysToExpiry, srcUse });
			}
		}
		Map<Integer, String[]> itemInfo = itemInfo(items);
		Map<Integer, Object[]> storeInfo = storeInfo(facs);
		for (Object[] p : picks) {
			Object[] b = (Object[]) p[0];
			Stat t = (Stat) p[1];
			int move = (Integer) p[2];
			BigDecimal unitCost = (BigDecimal) p[3];
			Integer src = toInt(b[0]);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("itemID", toInt(b[1]));
			m.put("itemName", itemInfo.getOrDefault(toInt(b[1]), new String[2])[0]);
			m.put("batchID", toInt(b[4]));
			m.put("batchNo", b[2]);
			m.put("expiryDate", StockSupport.dateStr(b[3]));
			m.put("daysToExpiry", p[4]);
			m.put("fromFacilityID", src);
			m.put("fromStoreName", storeInfo.getOrDefault(src, new Object[3])[0]);
			m.put("fromAvgDailyUse", round1((Double) p[5]));
			m.put("batchQty", toIntOrZero(b[5]));
			m.put("toFacilityID", t.facilityId);
			m.put("toStoreName", storeInfo.getOrDefault(t.facilityId, new Object[3])[0]);
			m.put("toAvgDailyUse", round1(t.avgDailyUse));
			m.put("toUsableStock", t.usable);
			m.put("suggestedQty", move);
			m.put("unitCost", unitCost);
			m.put("valueSaved", unitCost == null ? null
					: unitCost.multiply(BigDecimal.valueOf(move)).setScale(2, RoundingMode.HALF_UP));
			m.put("suggestionRef", toInt(b[4]) + ":" + t.facilityId);
			out.add(m);
		}
		out.sort(Comparator.comparing((Map<String, Object> m) -> (BigDecimal) m.get("valueSaved"),
				Comparator.nullsLast(Comparator.reverseOrder())));
		return out;
	}

	/** Same rule as inventory/getTransferDestinations: National -> any lower store; State -> its districts; District -> its blocks. */
	private static boolean canTransfer(Store from, Store to) {
		if (StockContext.NATIONAL.equals(from.level)) {
			return !StockContext.NATIONAL.equals(to.level);
		}
		if (StockContext.STATE.equals(from.level)) {
			return StockContext.DISTRICT.equals(to.level) && Objects.equals(from.stateId, to.stateId);
		}
		if (StockContext.DISTRICT.equals(from.level)) {
			return StockContext.BLOCK.equals(to.level) && Objects.equals(from.districtId, to.districtId);
		}
		return false;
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
			tasks.add(task("STOCK_OUT_RISK", critical ? "HIGH" : "MEDIUM", risk.size(), null,
					risk.size() + (risk.size() == 1 ? " item is" : " items are") + " running out with no indent raised",
					"RAISE_INDENT", new ArrayList<>(new LinkedHashSet<>(risk))));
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
			tasks.add(task("EXPIRED_STOCK", "HIGH", expired.size(), maxDays(expired),
					expired.size() + (expired.size() == 1 ? " batch has" : " batches have") + " expired stock to write off",
					"STOCK_ADJUSTMENT", ids(expired)));
		}
		List<Map<String, Object>> rebalance = suggestTransfers(scope, cfg);
		if (!rebalance.isEmpty()) {
			List<Integer> batchIds = new ArrayList<>();
			rebalance.forEach(r -> batchIds.add((Integer) r.get("batchID")));
			tasks.add(task("EXPIRY_REBALANCE", "MEDIUM", rebalance.size(), null, rebalance.size()
					+ (rebalance.size() == 1 ? " expiring batch" : " expiring batches") + " can be moved to a store that needs it",
					"STOCK_TRANSFER", new ArrayList<>(new LinkedHashSet<>(batchIds))));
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
		if (!own.isEmpty()) {
			@SuppressWarnings("unchecked")
			List<Object[]> drafts = em.createNativeQuery("SELECT r.IndentID, DATEDIFF(CURDATE(), DATE(r.CreatedDate)) "
					+ "FROM t_indent_request r WHERE r.Deleted = 0 AND r.FromFacilityID IN (:s) AND r.Status = 'Draft' "
					+ "AND r.CreatedDate <= :d").setParameter("s", own)
					.setParameter("d", java.sql.Timestamp.valueOf(LocalDate.now().minusDays(cfg.draftIndentDays).atTime(23, 59, 59)))
					.getResultList();
			if (!drafts.isEmpty()) {
				tasks.add(task("DRAFT_INDENT", "LOW", drafts.size(), maxDays(drafts), drafts.size()
						+ (drafts.size() == 1 ? " indent is" : " indents are") + " still in Draft", "MY_INDENTS", ids(drafts)));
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
		int n = rs.size();
		String text;
		if ("TRANSFER_RECEIPT".equals(type)) {
			text = n + (n == 1 ? " transfer has arrived" : " transfers have arrived");
		} else if ("DISCREPANCY_OPEN".equals(type)) {
			text = n + (n == 1 ? " discrepancy to close" : " discrepancies to close");
		} else if ("INDENT_APPROVAL".equals(type)) {
			text = n + (n == 1 ? " indent is" : " indents are") + " waiting for your approval";
		} else {
			text = n + (n == 1 ? " local purchase is" : " local purchases are") + " waiting for your approval";
		}
		tasks.add(task(type, priority, n, oldest, text, screen, ids(rs)));
	}

	private static Map<String, Object> task(String type, String priority, int count, Integer oldestDays, String title,
			String screen, List<Integer> ids) {
		Map<String, Object> t = new LinkedHashMap<>();
		t.put("type", type);
		t.put("priority", priority);
		t.put("count", count);
		t.put("oldestDays", oldestDays);
		t.put("title", title);
		Map<String, Object> target = new LinkedHashMap<>();
		target.put("screen", screen);
		target.put("ids", ids.size() > MAX_PAGE ? ids.subList(0, MAX_PAGE) : ids);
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
