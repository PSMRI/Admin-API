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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iemr.admin.service.indent.IndentAccess;
import com.iemr.admin.service.indent.IndentAccess.StoreContext;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.indent.IndentUserResolver;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Shared helpers of the Stock Movement API: user / store context from the token,
 * system document numbers, the stock ledger, audit, batch stock with row locks and
 * request parsing.
 */
@Component
public class StockSupport {

	@PersistenceContext
	private EntityManager em;

	private final IndentAccess access;
	private final IndentUserResolver userResolver;

	/** FEFO (earliest expiry first) or FIFO (oldest entry first). */
	@Value("${inventory.stock.issue-method:FEFO}")
	private String issueMethod;

	/** A batch expiring within this many days is flagged nearExpiry. */
	@Value("${inventory.stock.near-expiry-days:90}")
	private int nearExpiryDays;

	public StockSupport(IndentAccess access, IndentUserResolver userResolver) {
		this.access = access;
		this.userResolver = userResolver;
	}

	/* ================================================================== */
	/* User / store context */
	/* ================================================================== */

	private StoreContext storeForPsm(Integer userId, Integer psm, boolean viewerAllowed) {
		try {
			return access.resolveStoreForPsm(userId, psm);
		} catch (IndentException e) {
			if (!viewerAllowed || e.getStatusCode() != IndentException.FORBIDDEN) {
				throw e;
			}
			// global roles (Super Admin ...) without a store still see the screens
			StoreContext viewer = access.resolveViewer(userId, null);
			if (viewer.globalViewer && viewer.facilityId == null) {
				return viewer;
			}
			throw e;
		}
	}

	/** Store context of the caller; a store mapping is required. */
	public StockContext requireStore(HttpServletRequest request, Integer usrMappingId) {
		return requireStore(request, usrMappingId, null);
	}

	/** Like {@link #requireStore(HttpServletRequest, Integer)}, choosing the store by service line when no usrMappingId. */
	public StockContext requireStore(HttpServletRequest request, Integer usrMappingId, Integer providerServiceMapId) {
		StockContext ctx = context(request, usrMappingId, providerServiceMapId, false);
		if (!ctx.hasStore()) {
			throw StockException.forbidden("No Inventory store is mapped to the logged-in user");
		}
		return ctx;
	}

	/** Context of the caller; global roles (Super Admin etc.) without a store are allowed when viewerAllowed. */
	public StockContext context(HttpServletRequest request, Integer usrMappingId, boolean viewerAllowed) {
		return context(request, usrMappingId, null, viewerAllowed);
	}

	/**
	 * Context for a store chosen on screen (M1 / M3): usrMappingId names the mapping; without it,
	 * providerServiceMapId (Serviceline -> State) picks the user's store of that service line.
	 * When both are sent the mapping must belong to that providerServiceMapId.
	 */
	public StockContext context(HttpServletRequest request, Integer usrMappingId, Integer providerServiceMapId,
			boolean viewerAllowed) {
		Integer userId;
		StoreContext store;
		try {
			userId = userResolver.userId(request);
			if (usrMappingId == null && providerServiceMapId != null) {
				store = storeForPsm(userId, providerServiceMapId, viewerAllowed);
			} else {
				store = viewerAllowed ? access.resolveViewer(userId, usrMappingId)
						: access.resolveStore(userId, usrMappingId);
				if (providerServiceMapId != null && store.facilityId != null
						&& !providerServiceMapId.equals(store.providerServiceMapId)) {
					throw IndentException.badRequest("The store of usrMappingID " + store.usrMappingId
							+ " belongs to another service line (providerServiceMapID " + store.providerServiceMapId
							+ "), not " + providerServiceMapId);
				}
			}
		} catch (IndentException e) {
			int code = e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: e.getStatusCode() == IndentException.FORBIDDEN ? StockException.FORBIDDEN
							: StockException.VALIDATION;
			throw new StockException(code, e.getMessage());
		}
		StockContext ctx = new StockContext();
		ctx.userId = userId;
		ctx.usrMappingId = store.usrMappingId;
		ctx.roleId = store.roleId;
		ctx.roleName = store.roleName;
		ctx.storeId = store.facilityId;
		ctx.storeName = store.facilityName;
		ctx.storeCode = store.facilityCode;
		ctx.parentStoreId = store.parentFacilityId;
		ctx.providerServiceMapId = store.providerServiceMapId;
		ctx.canViewPrice = store.canViewPrice;
		ctx.approver = store.approver;
		ctx.requester = store.requester;
		ctx.globalViewer = store.globalViewer;
		ctx.userFullName = store.storeManagerName;
		ctx.userName = userName(userId);
		if (ctx.storeId != null) {
			Object[] f = facility(ctx.storeId);
			if (f != null) {
				ctx.stateId = toInt(f[4]);
				ctx.districtId = toInt(f[5]);
				ctx.blockId = toInt(f[6]);
			}
			String typed = levelFromTypeName(facilityTypeName(ctx.storeId));
			ctx.level = typed != null ? typed : levelOf(ctx.stateId, ctx.districtId, ctx.blockId);
			if (ctx.parentStoreId != null) {
				Object[] p = facility(ctx.parentStoreId);
				ctx.parentStoreName = p == null ? null : (String) p[1];
			}
		} else {
			ctx.level = StockContext.NATIONAL;
		}
		return ctx;
	}

	/** Level of a store from its location: block set = Block/TU, district = District, state = State, none = National. */
	public static String levelOf(Integer stateId, Integer districtId, Integer blockId) {
		if (blockId != null) {
			return StockContext.BLOCK;
		}
		if (districtId != null) {
			return StockContext.DISTRICT;
		}
		if (stateId != null) {
			return StockContext.STATE;
		}
		return StockContext.NATIONAL;
	}

	/**
	 * Level from the facility type name: "National Store" -> National, "State Store" -> State,
	 * "District Store" -> District, "Block Store" / "BlockStore" / "TU Store" -> Block/TU.
	 * Null when the name says nothing (then the location columns decide).
	 */
	public static String levelFromTypeName(String name) {
		if (name == null) {
			return null;
		}
		String n = name.toLowerCase(Locale.ROOT);
		if (n.contains("national")) {
			return StockContext.NATIONAL;
		}
		if (n.contains("state")) {
			return StockContext.STATE;
		}
		if (n.contains("district")) {
			return StockContext.DISTRICT;
		}
		if (n.contains("block") || n.matches(".*\\btu\\b.*")) {
			return StockContext.BLOCK;
		}
		return null;
	}

	public String facilityTypeName(Integer facilityId) {
		@SuppressWarnings("unchecked")
		List<Object> rows = em.createNativeQuery("SELECT t.FacilityTypeName FROM m_facility f "
				+ "JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID WHERE f.FacilityID = :id")
				.setParameter("id", facilityId).getResultList();
		return rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).toString();
	}

	/**
	 * Active stores of a level inside a location (state, + district, + block; null = any).
	 * A facility's level comes from its type name when the name says it, else from its location
	 * columns. When a location has stores typed for the level, only those count (so PHCs / SCs
	 * in a block are not taken for the Block store). Order: child of preferParent first, then
	 * typed, then FacilityID. Rows: [FacilityID, StateID, DistrictID, BlockID].
	 */
	public List<Object[]> storesAt(String level, Integer stateId, Integer districtId, Integer blockId,
			Integer preferParent) {
		return storesAt(level, stateId, districtId, blockId, preferParent, null);
	}

	/**
	 * M2: as above, but only stores of a service (m_servicemaster.ServiceID, e.g. StopTB). A store's
	 * service is that of its own ProviderServiceMapID, else of the user mappings on it; a store
	 * with neither is kept only when no store of the location has a known service.
	 */
	public List<Object[]> storesAt(String level, Integer stateId, Integer districtId, Integer blockId,
			Integer preferParent, Integer serviceId) {
		StringBuilder sql = new StringBuilder("SELECT f.FacilityID, f.StateID, f.DistrictID, f.BlockID, "
				+ "f.ParentFacilityID, t.FacilityTypeName, fp.ServiceID, "
				+ "(SELECT GROUP_CONCAT(DISTINCT p2.ServiceID) FROM m_userservicerolemapping u2 "
				+ " JOIN m_providerservicemapping p2 ON p2.ProviderServiceMapID = u2.ProviderServiceMapID "
				+ " WHERE u2.FacilityID = f.FacilityID AND u2.Deleted = 0) "
				+ "FROM m_facility f LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID "
				+ "LEFT JOIN m_providerservicemapping fp ON fp.ProviderServiceMapID = f.ProviderServiceMapID "
				+ "WHERE (f.Deleted IS NULL OR f.Deleted = 0)");
		if (stateId != null) {
			sql.append(" AND f.StateID = :s");
		}
		if (districtId != null) {
			sql.append(" AND f.DistrictID = :d");
		}
		if (blockId != null) {
			sql.append(" AND f.BlockID = :b");
		}
		jakarta.persistence.Query q = em.createNativeQuery(sql.toString());
		if (stateId != null) {
			q.setParameter("s", stateId);
		}
		if (districtId != null) {
			q.setParameter("d", districtId);
		}
		if (blockId != null) {
			q.setParameter("b", blockId);
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = q.getResultList();
		// group key = the location the level is about (state / district / block)
		Map<Integer, List<Object[]>> typed = new java.util.LinkedHashMap<>();
		Map<Integer, List<Object[]>> byColumns = new java.util.LinkedHashMap<>();
		for (Object[] r : rows) {
			Integer st = toInt(r[1]);
			Integer di = toInt(r[2]);
			Integer bl = toInt(r[3]);
			Integer key = StockContext.STATE.equals(level) ? st : StockContext.DISTRICT.equals(level) ? di : bl;
			if (key == null && !StockContext.NATIONAL.equals(level)) {
				continue;
			}
			String t = levelFromTypeName((String) r[5]);
			if (t != null) {
				if (t.equals(level)) {
					typed.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
				}
			} else if (level.equals(levelOf(st, di, bl))) {
				byColumns.computeIfAbsent(key, k -> new ArrayList<>()).add(r);
			}
		}
		List<Object[]> out = new ArrayList<>();
		java.util.Set<Integer> keys = new java.util.LinkedHashSet<>(typed.keySet());
		keys.addAll(byColumns.keySet());
		for (Integer k : keys) {
			List<Object[]> c = typed.containsKey(k) ? typed.get(k) : byColumns.get(k);
			if (serviceId != null) {
				c = ofService(c, serviceId);
				if (c.isEmpty()) {
					continue;
				}
			}
			c.sort((a, b) -> {
				boolean pa = preferParent != null && preferParent.equals(toInt(a[4]));
				boolean pb = preferParent != null && preferParent.equals(toInt(b[4]));
				if (pa != pb) {
					return pa ? -1 : 1;
				}
				return Integer.compare(toInt(a[0]), toInt(b[0]));
			});
			out.addAll(c);
		}
		return out;
	}

	/** Stores of the service; stores with no known service count only when none has one. */
	private static List<Object[]> ofService(List<Object[]> stores, Integer serviceId) {
		List<Object[]> match = new ArrayList<>();
		List<Object[]> unknown = new ArrayList<>();
		boolean anyKnown = false;
		for (Object[] s : stores) {
			java.util.Set<Integer> services = new java.util.HashSet<>();
			if (s[6] != null) {
				services.add(toInt(s[6]));
			}
			if (s[7] != null) {
				for (String x : s[7].toString().split(",")) {
					if (!x.isBlank()) {
						services.add(Integer.valueOf(x.trim()));
					}
				}
			}
			if (services.isEmpty()) {
				unknown.add(s);
			} else {
				anyKnown = true;
				if (services.contains(serviceId)) {
					match.add(s);
				}
			}
		}
		return !match.isEmpty() ? match : anyKnown ? match : unknown;
	}

	/** [ServiceID, ServiceName] of a ProviderServiceMapID; null when unknown. */
	public Object[] serviceOf(Integer providerServiceMapId) {
		if (providerServiceMapId == null) {
			return null;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT s.ServiceID, s.ServiceName FROM m_providerservicemapping p "
				+ "JOIN m_servicemaster s ON s.ServiceID = p.ServiceID WHERE p.ProviderServiceMapID = :p")
				.setParameter("p", providerServiceMapId).getResultList();
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** Name of a state / district / block, for messages. */
	public String locationName(Integer stateId, Integer districtId, Integer blockId) {
		String sql = blockId != null ? "SELECT BlockName FROM m_districtblock WHERE BlockID = :id"
				: districtId != null ? "SELECT DistrictName FROM m_district WHERE DistrictID = :id"
						: "SELECT StateName FROM m_state WHERE StateID = :id";
		Integer id = blockId != null ? blockId : districtId != null ? districtId : stateId;
		if (id == null) {
			return "the destination";
		}
		@SuppressWarnings("unchecked")
		List<Object> rows = em.createNativeQuery(sql).setParameter("id", id).getResultList();
		return rows.isEmpty() || rows.get(0) == null ? (blockId != null ? "block " : districtId != null ? "district "
				: "state ") + id : rows.get(0).toString();
	}

	public void requireLevel(StockContext ctx, String action, String... levels) {
		for (String l : levels) {
			if (l.equals(ctx.level)) {
				return;
			}
		}
		throw StockException.forbidden(ctx.level + " level users cannot " + action);
	}

	/** FacilityID, FacilityName, FacilityCode, ParentFacilityID, StateID, DistrictID, BlockID; null when inactive. */
	public Object[] facility(Integer facilityId) {
		if (facilityId == null) {
			return null;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT f.FacilityID, f.FacilityName, f.FacilityCode, "
				+ "f.ParentFacilityID, f.StateID, f.DistrictID, f.BlockID FROM m_facility f "
				+ "WHERE f.FacilityID = :id AND (f.Deleted IS NULL OR f.Deleted = 0)").setParameter("id", facilityId)
				.getResultList();
		return rows.isEmpty() ? null : rows.get(0);
	}

	/** facilityId -> { storeName, stateName, districtName, blockName }. */
	public Map<Integer, String[]> storeLocations(Collection<Integer> facilityIds) {
		Map<Integer, String[]> out = new HashMap<>();
		if (facilityIds == null || facilityIds.isEmpty()) {
			return out;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT f.FacilityID, f.FacilityName, s.StateName, d.DistrictName, "
				+ "b.BlockName FROM m_facility f LEFT JOIN m_state s ON s.StateID = f.StateID "
				+ "LEFT JOIN m_district d ON d.DistrictID = f.DistrictID "
				+ "LEFT JOIN m_districtblock b ON b.BlockID = f.BlockID WHERE f.FacilityID IN (:ids)")
				.setParameter("ids", facilityIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), new String[] { (String) r[1], (String) r[2], (String) r[3], (String) r[4] });
		}
		return out;
	}

	public String userName(Integer userId) {
		@SuppressWarnings("unchecked")
		List<Object> rows = em.createNativeQuery("SELECT u.UserName FROM m_user u WHERE u.UserID = :id")
				.setParameter("id", userId).getResultList();
		return rows.isEmpty() || rows.get(0) == null ? String.valueOf(userId) : rows.get(0).toString();
	}

	/* ================================================================== */
	/* Document numbers: PREFIX/CODE/YEAR/000001 */
	/* ================================================================== */

	/** Next number for the document type; must run inside a transaction. */
	public String nextNumber(String docType, StockContext ctx) {
		int year = LocalDate.now().getYear();
		em.createNativeQuery("INSERT INTO t_stock_doc_sequence (DocType, SeqYear, LastValue) "
				+ "VALUES (:t, :y, LAST_INSERT_ID(1)) ON DUPLICATE KEY UPDATE LastValue = LAST_INSERT_ID(LastValue + 1)")
				.setParameter("t", docType).setParameter("y", year).executeUpdate();
		long value = ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).longValue();
		return format(docType, ctx, year, value);
	}

	/** The number the next save would get (preview only; the final number is given on save). */
	public String previewNumber(String docType, StockContext ctx) {
		int year = LocalDate.now().getYear();
		@SuppressWarnings("unchecked")
		List<Object> rows = em.createNativeQuery("SELECT LastValue FROM t_stock_doc_sequence "
				+ "WHERE DocType = :t AND SeqYear = :y").setParameter("t", docType).setParameter("y", year)
				.getResultList();
		long last = rows.isEmpty() ? 0 : ((Number) rows.get(0)).longValue();
		return format(docType, ctx, year, last + 1);
	}

	private static String format(String docType, StockContext ctx, int year, long value) {
		return docType + "/" + storeCode(ctx) + "/" + year + "/" + String.format(Locale.ROOT, "%06d", value);
	}

	private static String storeCode(StockContext ctx) {
		if (ctx.storeId == null || StockContext.NATIONAL.equals(ctx.level)) {
			return "NAT";
		}
		String code = ctx.storeCode == null ? "" : ctx.storeCode.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
		if (code.isEmpty()) {
			return "S" + ctx.storeId;
		}
		return code.length() > 10 ? code.substring(0, 10) : code;
	}

	/* ================================================================== */
	/* Stock ledger and audit */
	/* ================================================================== */

	public void ledger(Integer facilityId, Integer itemId, String batchNo, Date expiry, String movementType,
			int inQty, int outQty, BigDecimal unitCost, String refType, Integer refId, String refNo, String user) {
		em.createNativeQuery("INSERT INTO t_stock_ledger (FacilityID, ItemID, BatchNo, ExpiryDate, MovementType, "
				+ "InQty, OutQty, UnitCost, RefType, RefID, RefNo, CreatedBy) "
				+ "VALUES (:f, :i, :b, :e, :t, :in, :out, :c, :rt, :ri, :rn, :u)").setParameter("f", facilityId)
				.setParameter("i", itemId).setParameter("b", batchNo).setParameter("e", expiry)
				.setParameter("t", movementType).setParameter("in", inQty).setParameter("out", outQty)
				.setParameter("c", unitCost == null ? null : unitCost.setScale(2, RoundingMode.HALF_UP))
				.setParameter("rt", refType).setParameter("ri", refId).setParameter("rn", refNo)
				.setParameter("u", user).executeUpdate();
	}

	/**
	 * S9.1: may the caller see this store's data? Own location and below: National / global
	 * viewers all stores, State the stores of its state, District of its district, Block / TU its
	 * own store and the camps of its block.
	 */
	public boolean canSeeStore(StockContext ctx, Integer facilityId) {
		if (ctx.globalViewer || ctx.isLevel(StockContext.NATIONAL)) {
			return true;
		}
		if (facilityId == null || !ctx.hasStore()) {
			return false;
		}
		if (facilityId.equals(ctx.storeId)) {
			return true;
		}
		Object[] f = facility(facilityId);
		if (f == null) {
			return false;
		}
		if (ctx.isLevel(StockContext.STATE)) {
			return ctx.stateId != null && ctx.stateId.equals(toInt(f[4]));
		}
		if (ctx.isLevel(StockContext.DISTRICT)) {
			return ctx.districtId != null && ctx.districtId.equals(toInt(f[5]));
		}
		return ctx.blockId != null && ctx.blockId.equals(toInt(f[6])) && !facilityId.equals(ctx.parentStoreId);
	}

	/** 403 unless {@link #canSeeStore}: a user sees only their own location and below. */
	public void requireVisible(StockContext ctx, Integer facilityId, String what) {
		if (!canSeeStore(ctx, facilityId)) {
			throw StockException.forbidden(what + " belongs to a store outside your location");
		}
	}

	private Boolean auditHasLocation;

	/**
	 * True once the migration (AMRIT-DB V165, Admin-API db/inventory_audit_location.sql) added the
	 * UserID / location columns to t_inventory_audit. Only a positive answer is cached, so the
	 * columns are picked up without a restart once the migration runs.
	 */
	public boolean auditHasLocation() {
		if (!Boolean.TRUE.equals(auditHasLocation)) {
			Object n = em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() "
					+ "AND TABLE_NAME = 't_inventory_audit' AND COLUMN_NAME = 'FacilityID'").getSingleResult();
			auditHasLocation = n != null && ((Number) n).intValue() > 0;
		}
		return auditHasLocation;
	}

	/** S9.3: audit entry with the user and the store / location it happened at. */
	public void audit(StockContext ctx, String entityType, Integer entityId, String action, String oldValue,
			String newValue) {
		if (!auditHasLocation()) {
			audit(entityType, entityId, action, oldValue, newValue, ctx.userName);
			return;
		}
		em.createNativeQuery("INSERT INTO t_inventory_audit (EntityType, EntityID, Action, OldValue, NewValue, CreatedBy, "
				+ "UserID, ProviderServiceMapID, StateID, DistrictID, BlockID, FacilityID, Source) "
				+ "VALUES (:t, :i, :a, :o, :n, :u, :uid, :p, :s, :d, :b, :f, 'inventory')").setParameter("t", entityType)
				.setParameter("i", entityId).setParameter("a", action).setParameter("o", oldValue)
				.setParameter("n", newValue).setParameter("u", ctx.userName).setParameter("uid", ctx.userId)
				.setParameter("p", ctx.providerServiceMapId).setParameter("s", ctx.stateId)
				.setParameter("d", ctx.districtId).setParameter("b", ctx.blockId).setParameter("f", ctx.storeId)
				.executeUpdate();
	}

	public void audit(String entityType, Integer entityId, String action, String oldValue, String newValue,
			String user) {
		em.createNativeQuery("INSERT INTO t_inventory_audit (EntityType, EntityID, Action, OldValue, NewValue, "
				+ "CreatedBy) VALUES (:t, :i, :a, :o, :n, :u)").setParameter("t", entityType).setParameter("i", entityId)
				.setParameter("a", action).setParameter("o", oldValue).setParameter("n", newValue).setParameter("u", user)
				.executeUpdate();
	}

	public Integer lastInsertId() {
		return ((Number) em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult()).intValue();
	}

	/* ================================================================== */
	/* Batch stock (t_itemstockentry) */
	/* ================================================================== */

	/** Result of taking stock out of one item + batch. */
	public static class Taken {
		public Date expiryDate;
		public BigDecimal unitCost;
	}

	/**
	 * Locks the item + batch rows of the store (SELECT ... FOR UPDATE) and takes
	 * the quantity out, oldest expiry first, so two users cannot oversell.
	 */
	public Taken takeStock(Integer facilityId, Integer itemId, String batchNo, int quantity, String what) {
		List<Object[]> rows = lockBatchRows(facilityId, itemId, batchNo);
		int available = 0;
		for (Object[] r : rows) {
			available += toIntOrZero(r[1]);
		}
		if (available < quantity) {
			throw StockException.invalid(what + " quantity exceeds available stock for batch "
					+ (batchNo == null ? "(no batch)" : batchNo) + ". Available: " + available + ", requested: "
					+ quantity + ".");
		}
		Taken taken = new Taken();
		BigDecimal cost = BigDecimal.ZERO;
		int remaining = quantity;
		for (Object[] r : rows) {
			if (remaining == 0) {
				break;
			}
			int inHand = toIntOrZero(r[1]);
			int use = Math.min(inHand, remaining);
			if (use <= 0) {
				continue;
			}
			em.createNativeQuery("UPDATE t_itemstockentry SET QuantityInHand = QuantityInHand - :q "
					+ "WHERE ItemStockEntryID = :id").setParameter("q", use).setParameter("id", toInt(r[0]))
					.executeUpdate();
			if (taken.expiryDate == null && r[2] != null) {
				taken.expiryDate = toDate(r[2]);
			}
			BigDecimal rowCost = unitCostOf(r[3], r[4]);
			if (rowCost != null) {
				cost = cost.add(rowCost.multiply(BigDecimal.valueOf(use)));
			}
			remaining -= use;
		}
		taken.unitCost = quantity == 0 ? null : cost.divide(BigDecimal.valueOf(quantity), 4, RoundingMode.HALF_UP);
		return taken;
	}

	/** Available quantity of an item + batch at a store (no lock). */
	public int availableQty(Integer facilityId, Integer itemId, String batchNo) {
		Object v = em.createNativeQuery("SELECT COALESCE(SUM(s.QuantityInHand), 0) FROM t_itemstockentry s "
				+ "WHERE s.FacilityID = :f AND s.ItemID = :i AND " + batchClause(batchNo)
				+ " AND (s.Deleted IS NULL OR s.Deleted = 0)").setParameter("f", facilityId).setParameter("i", itemId)
				.setParameter("b", batchNo == null ? "" : batchNo).getSingleResult();
		return toIntOrZero(v);
	}

	@SuppressWarnings("unchecked")
	private List<Object[]> lockBatchRows(Integer facilityId, Integer itemId, String batchNo) {
		return em.createNativeQuery("SELECT s.ItemStockEntryID, s.QuantityInHand, s.ExpiryDate, s.TotalCostPrice, "
				+ "s.Quantity FROM t_itemstockentry s WHERE s.FacilityID = :f AND s.ItemID = :i AND "
				+ batchClause(batchNo) + " AND (s.Deleted IS NULL OR s.Deleted = 0) AND s.QuantityInHand > 0 "
				+ "ORDER BY s.ExpiryDate IS NULL, s.ExpiryDate, s.ItemStockEntryID FOR UPDATE")
				.setParameter("f", facilityId).setParameter("i", itemId).setParameter("b", batchNo == null ? "" : batchNo)
				.getResultList();
	}

	private static String batchClause(String batchNo) {
		return batchNo == null ? "(s.BatchNo IS NULL OR s.BatchNo = :b)" : "s.BatchNo = :b";
	}

	/** Adds stock to a store as a new batch row (same batch, expiry and unit cost). */
	public void addStock(Integer facilityId, Integer itemId, String batchNo, Date expiry, int quantity,
			BigDecimal unitCost, String entryType, Integer entryTypeId, String user) {
		BigDecimal total = unitCost == null ? null
				: unitCost.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
		em.createNativeQuery("INSERT INTO t_itemstockentry (FacilityID, ItemID, Quantity, QuantityInHand, "
				+ "TotalCostPrice, BatchNo, ExpiryDate, EntryTypeID, EntryType, Deleted, Processed, CreatedBy) "
				+ "VALUES (:f, :i, :q, :q, :c, :b, :e, :et, :t, 0, 'N', :u)").setParameter("f", facilityId)
				.setParameter("i", itemId).setParameter("q", quantity).setParameter("c", total)
				.setParameter("b", batchNo).setParameter("e", expiry).setParameter("et", entryTypeId)
				.setParameter("t", entryType).setParameter("u", user).executeUpdate();
	}

	/** Batches of an item with stock at the store, ordered by the configured issue method. */
	@SuppressWarnings("unchecked")
	/**
	 * T1: Item Issue Method (m_itemcategory.IssueType, set in Item Issue Method Config) and expiry
	 * alert days (m_itemcategory.AlertBeforeDays, Expiry Date Alert Config) of an item's category.
	 * Returns [issueMethod, alertDays]; the inventory.stock.* properties fill what is not set.
	 */
	public Object[] issueConfig(Integer itemId) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT c.IssueType, c.AlertBeforeDays FROM m_item i "
				+ "JOIN m_itemcategory c ON c.ItemCategoryID = i.ItemCategoryID WHERE i.ItemID = :i")
				.setParameter("i", itemId).getResultList();
		String method = rows.isEmpty() || rows.get(0)[0] == null || rows.get(0)[0].toString().isBlank() ? issueMethod
				: rows.get(0)[0].toString().trim().toUpperCase(Locale.ROOT);
		Integer days = rows.isEmpty() || rows.get(0)[1] == null ? nearExpiryDays : toInt(rows.get(0)[1]);
		return new Object[] { method, days };
	}

	public List<Object[]> batches(Integer facilityId, Integer itemId) {
		String method = (String) issueConfig(itemId)[0];
		String order = "FIFO".equalsIgnoreCase(method) ? "MIN(s.ItemStockEntryID)"
				: "LIFO".equalsIgnoreCase(method) ? "MIN(s.ItemStockEntryID) DESC"
						: "MIN(s.ExpiryDate) IS NULL, MIN(s.ExpiryDate), MIN(s.ItemStockEntryID)";
		return em.createNativeQuery("SELECT s.BatchNo, MIN(s.ExpiryDate), SUM(s.QuantityInHand), "
				+ "SUM(s.TotalCostPrice), SUM(s.Quantity) FROM t_itemstockentry s "
				+ "WHERE s.FacilityID = :f AND s.ItemID = :i AND (s.Deleted IS NULL OR s.Deleted = 0) "
				+ "AND s.QuantityInHand > 0 AND (s.ExpiryDate IS NULL OR s.ExpiryDate >= CURDATE()) "
				+ "GROUP BY s.BatchNo ORDER BY " + order).setParameter("f", facilityId).setParameter("i", itemId)
				.getResultList();
	}

	public boolean isNearExpiry(Date expiry) {
		return isNearExpiry(expiry, nearExpiryDays);
	}

	public boolean isNearExpiry(Date expiry, int alertDays) {
		return expiry != null && !expiry.toLocalDate().isAfter(LocalDate.now().plusDays(alertDays));
	}

	public int nearExpiryDays() {
		return nearExpiryDays;
	}

	/** Unit cost of a stock row = TotalCostPrice / Quantity. */
	public static BigDecimal unitCostOf(Object totalCost, Object quantity) {
		if (totalCost == null || quantity == null) {
			return null;
		}
		BigDecimal q = new BigDecimal(quantity.toString());
		if (q.signum() <= 0) {
			return null;
		}
		return new BigDecimal(totalCost.toString()).divide(q, 4, RoundingMode.HALF_UP);
	}

	/* ================================================================== */
	/* Items */
	/* ================================================================== */

	/** itemId -> { itemName, isMedical (Boolean), itemCode } for active items. */
	public Map<Integer, Object[]> items(Collection<Integer> itemIds) {
		Map<Integer, Object[]> out = new HashMap<>();
		if (itemIds == null || itemIds.isEmpty()) {
			return out;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT i.ItemID, i.ItemName, i.IsMedical, i.ItemCode, i.Deleted "
				+ "FROM m_item i WHERE i.ItemID IN (:ids)").setParameter("ids", itemIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), new Object[] { r[1], toBool(r[2]), r[3], toBool(r[4]) });
		}
		return out;
	}

	/** Checks the item exists, is active and belongs to the item class. */
	public void requireItemOfClass(Map<Integer, Object[]> items, Integer itemId, String itemClass) {
		Object[] item = items.get(itemId);
		if (item == null || Boolean.TRUE.equals(item[3])) {
			throw StockException.invalid("Item " + itemId + " was not found or is inactive");
		}
		boolean medical = Boolean.TRUE.equals(item[1]);
		if (medical != isMedicines(itemClass)) {
			throw StockException.invalid("Item " + item[0] + " does not belong to " + itemClass);
		}
	}

	public static String normalizeItemClass(String itemClass) {
		if (itemClass == null) {
			throw StockException.invalid("itemClass is mandatory (Consumables or Medicines)");
		}
		String c = itemClass.trim();
		if (c.equalsIgnoreCase("Medicines") || c.equalsIgnoreCase("Medicine")) {
			return "Medicines";
		}
		if (c.equalsIgnoreCase("Consumables") || c.equalsIgnoreCase("Consumable")) {
			return "Consumables";
		}
		throw StockException.invalid("itemClass must be Consumables or Medicines");
	}

	public static boolean isMedicines(String itemClass) {
		return "Medicines".equals(itemClass);
	}

	/* ================================================================== */
	/* Request parsing */
	/* ================================================================== */

	public static String str(JsonObject o, String key) {
		if (o == null || !o.has(key) || o.get(key).isJsonNull()) {
			return null;
		}
		String v = o.get(key).getAsString().trim();
		return v.isEmpty() ? null : v;
	}

	public static String requireStr(JsonObject o, String key) {
		String v = str(o, key);
		if (v == null) {
			throw StockException.invalid(key + " is mandatory");
		}
		return v;
	}

	public static Integer integer(JsonObject o, String key) {
		String v = str(o, key);
		if (v == null) {
			return null;
		}
		try {
			return new BigDecimal(v).intValueExact();
		} catch (NumberFormatException | ArithmeticException e) {
			throw StockException.invalid(key + " must be a whole number");
		}
	}

	public static Integer requireInt(JsonObject o, String key) {
		Integer v = integer(o, key);
		if (v == null) {
			throw StockException.invalid(key + " is mandatory");
		}
		return v;
	}

	public static BigDecimal decimal(JsonObject o, String key) {
		String v = str(o, key);
		if (v == null) {
			return null;
		}
		try {
			return new BigDecimal(v);
		} catch (NumberFormatException e) {
			throw StockException.invalid(key + " must be a number");
		}
	}

	public static Date date(JsonObject o, String key) {
		String v = str(o, key);
		if (v == null) {
			return null;
		}
		try {
			return Date.valueOf(LocalDate.parse(v.length() > 10 ? v.substring(0, 10) : v));
		} catch (DateTimeParseException e) {
			throw StockException.invalid(key + " must be a date in yyyy-MM-dd format");
		}
	}

	public static boolean bool(JsonObject o, String key, boolean def) {
		if (o == null || !o.has(key) || o.get(key).isJsonNull()) {
			return def;
		}
		return o.get(key).getAsBoolean();
	}

	public static List<JsonObject> array(JsonObject o, String key) {
		List<JsonObject> out = new ArrayList<>();
		if (o == null || !o.has(key) || !o.get(key).isJsonArray()) {
			return out;
		}
		JsonArray arr = o.getAsJsonArray(key);
		for (JsonElement e : arr) {
			if (e.isJsonObject()) {
				out.add(e.getAsJsonObject());
			}
		}
		return out;
	}

	public static void notFuture(Date d, String key) {
		if (d != null && d.toLocalDate().isAfter(LocalDate.now())) {
			throw StockException.invalid(key + " cannot be a future date");
		}
	}

	public static int pageNo(JsonObject o) {
		Integer p = integer(o, "pageNo");
		return p == null || p < 1 ? 1 : p;
	}

	public static int pageSize(JsonObject o) {
		Integer s = integer(o, "pageSize");
		return s == null || s < 1 ? 20 : Math.min(s, 500);
	}

	/* ================================================================== */
	/* Conversions */
	/* ================================================================== */

	public static Integer toInt(Object o) {
		return o == null ? null : ((Number) o).intValue();
	}

	public static int toIntOrZero(Object o) {
		return o == null ? 0 : ((Number) o).intValue();
	}

	public static Boolean toBool(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof Boolean) {
			return (Boolean) o;
		}
		if (o instanceof Number) {
			return ((Number) o).intValue() != 0;
		}
		if (o instanceof byte[]) {
			byte[] b = (byte[]) o;
			return b.length > 0 && b[0] != 0;
		}
		return Boolean.valueOf(o.toString());
	}

	public static Date toDate(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof Date) {
			return (Date) o;
		}
		if (o instanceof java.util.Date) {
			return new Date(((java.util.Date) o).getTime());
		}
		if (o instanceof LocalDate) {
			return Date.valueOf((LocalDate) o);
		}
		return Date.valueOf(o.toString().substring(0, 10));
	}

	public static String dateStr(Object o) {
		Date d = toDate(o);
		return d == null ? null : d.toLocalDate().toString();
	}

	public static String timestampStr(Object o) {
		return o == null ? null : o.toString().replace(' ', 'T');
	}

	public static BigDecimal money(BigDecimal v) {
		return v == null ? null : v.setScale(2, RoundingMode.HALF_UP);
	}

	public static BigDecimal money(Object v) {
		return v == null ? null : new BigDecimal(v.toString()).setScale(2, RoundingMode.HALF_UP);
	}

	/** "In Transit" / "IN_TRANSIT" / "in-transit" -> IN_TRANSIT. */
	public static String normStatus(String status) {
		return status == null ? "" : status.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
	}
}
