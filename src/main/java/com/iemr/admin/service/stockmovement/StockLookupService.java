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

import static com.iemr.admin.service.stockmovement.StockSupport.bool;
import static com.iemr.admin.service.stockmovement.StockSupport.dateStr;
import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.requireStr;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.toBool;
import static com.iemr.admin.service.stockmovement.StockSupport.toDate;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** Common lookups L1 - L8 of the Stock Movement API (BRD section 3). */
@Service
public class StockLookupService {

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	/** m_facilitytype.FacilityTypeID list of camps (comma separated); empty = type name contains "camp". */
	@Value("${inventory.camp.facility-type-ids:}")
	private String campFacilityTypeIds;

	public StockLookupService(StockSupport support) {
		this.support = support;
	}

	/* L1 inventory/getUserStoreContext */
	@Transactional(readOnly = true)
	public Map<String, Object> getUserStoreContext(StockContext ctx) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("userID", ctx.userId);
		m.put("userName", ctx.userName);
		m.put("userFullName", ctx.userFullName);
		m.put("usrMappingID", ctx.usrMappingId);
		m.put("roleName", ctx.roleName);
		m.put("level", ctx.level);
		m.put("storeID", ctx.storeId);
		m.put("storeName", ctx.storeName);
		m.put("parentStoreID", ctx.parentStoreId);
		m.put("parentStoreName", ctx.parentStoreName);
		m.put("stateID", ctx.stateId);
		m.put("districtID", ctx.districtId);
		m.put("blockID", ctx.blockId);
		m.put("providerServiceMapID", ctx.providerServiceMapId);
		m.put("canViewPrice", ctx.canViewPrice);
		return m;
	}

	/* L2 inventory/getManufacturers */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getManufacturers(StockContext ctx, JsonObject body) {
		Integer psm = psm(ctx, body);
		Query q = em.createNativeQuery("SELECT m.ManufacturerID, m.ManufacturerCode, m.ManufacturerName "
				+ "FROM m_manufacturer m WHERE (m.Deleted IS NULL OR m.Deleted = 0) "
				+ (psm == null ? "" : "AND m.ProviderServiceMapID = :psm ") + "ORDER BY m.ManufacturerName");
		if (psm != null) {
			q.setParameter("psm", psm);
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] row = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("manufacturerID", toInt(row[0]));
			m.put("manufacturerCode", row[1]);
			m.put("manufacturerName", row[2]);
			out.add(m);
		}
		return out;
	}

	/* L3 inventory/getSuppliers: master suppliers + (includeLocal) local suppliers of the user's state */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getSuppliers(StockContext ctx, JsonObject body) {
		Integer psm = psm(ctx, body);
		boolean includeLocal = bool(body, "includeLocal", true);
		StringBuilder sql = new StringBuilder("SELECT s.SupplierID, s.SupplierCode, s.SupplierName, s.CST_GST_No, "
				+ "CASE WHEN s.SupplierCode LIKE 'LOCAL-%' THEN 1 ELSE 0 END FROM m_supplier s "
				+ "WHERE (s.Deleted IS NULL OR s.Deleted = 0) AND (((s.SupplierCode IS NULL OR s.SupplierCode NOT LIKE 'LOCAL-%')");
		if (psm != null) {
			sql.append(" AND s.ProviderServiceMapID = :psm");
		}
		sql.append(")");
		if (includeLocal && ctx.stateId != null) {
			sql.append(" OR (s.SupplierCode LIKE 'LOCAL-%' AND s.StateID = :state)");
		}
		sql.append(") ORDER BY s.SupplierName");
		Query q = em.createNativeQuery(sql.toString());
		if (psm != null) {
			q.setParameter("psm", psm);
		}
		if (includeLocal && ctx.stateId != null) {
			q.setParameter("state", ctx.stateId);
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] row = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("supplierID", toInt(row[0]));
			m.put("supplierCode", row[1]);
			m.put("supplierName", row[2]);
			m.put("gstin", row[3]);
			m.put("isLocal", Boolean.TRUE.equals(toBool(row[4])));
			out.add(m);
		}
		return out;
	}

	/* L4 inventory/saveLocalSupplier: visible only within the user's state */
	@Transactional
	public Map<String, Object> saveLocalSupplier(StockContext ctx, JsonObject body) {
		support.requireLevel(ctx, "add a local supplier", StockContext.DISTRICT, StockContext.BLOCK);
		if (ctx.stateId == null) {
			throw StockException.invalid("Your store has no state, so a local supplier cannot be added");
		}
		String name = requireStr(body, "supplierName");
		if (name.length() > 100) {
			throw StockException.invalid("supplierName can have at most 100 characters");
		}
		Number dup = (Number) em.createNativeQuery("SELECT COUNT(*) FROM m_supplier s WHERE s.SupplierCode LIKE 'LOCAL-%' "
				+ "AND s.StateID = :st AND LOWER(TRIM(s.SupplierName)) = LOWER(:n) AND (s.Deleted IS NULL OR s.Deleted = 0)")
				.setParameter("st", ctx.stateId).setParameter("n", name).getSingleResult();
		if (dup.intValue() > 0) {
			throw StockException.invalid("Local supplier " + name + " already exists in your state");
		}
		// short code: m_supplier.SupplierCode is a small column. "LOCAL-" + yy + 6-digit yearly
		// sequence, e.g. LOCAL-26000012 (14 chars); the LOCAL- prefix marks local suppliers.
		String full = support.nextNumber("LSUP", ctx); // LSUP/<store>/<yyyy>/<nnnnnn>
		String[] parts = full.split("/");
		String code = "LOCAL-" + parts[2].substring(2) + parts[3];
		em.createNativeQuery("INSERT INTO m_supplier (SupplierName, SupplierDesc, SupplierCode, Status, ContactPerson, "
				+ "PhoneNo1, CST_GST_No, AddressLine1, StateID, DistrictID, ProviderServiceMapID, Deleted, CreatedBy) "
				+ "VALUES (:n, :d, :c, 'Active', :cp, :ph, :g, :a, :st, :di, :psm, 0, :u)").setParameter("n", name)
				.setParameter("d", "Local supplier").setParameter("c", code)
				.setParameter("cp", str(body, "contactPerson")).setParameter("ph", str(body, "phoneNo"))
				.setParameter("g", str(body, "gstin")).setParameter("a", str(body, "address"))
				.setParameter("st", ctx.stateId).setParameter("di", ctx.districtId)
				.setParameter("psm", ctx.providerServiceMapId).setParameter("u", ctx.userName).executeUpdate();
		Integer id = support.lastInsertId();
		support.audit("LOCAL_SUPPLIER", id, "SAVE", null, name, ctx.userName);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("supplierID", id);
		m.put("supplierName", name);
		return m;
	}

	/* L5 inventory/getItemsByClass */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getItemsByClass(StockContext ctx, JsonObject body) {
		String itemClass = StockSupport.normalizeItemClass(requireStr(body, "itemClass"));
		String search = str(body, "searchText");
		boolean onlyInStock = bool(body, "onlyInStock", false);
		StringBuilder sql = new StringBuilder("SELECT i.ItemID, i.ItemCode, i.ItemName, u.UOMName, i.Strength, "
				+ "f.ItemFormName FROM m_item i LEFT JOIN m_uom u ON u.UOMID = i.UOMID "
				+ "LEFT JOIN m_itemform f ON f.ItemFormID = i.ItemFormID "
				+ "WHERE (i.Deleted IS NULL OR i.Deleted = 0) AND (i.Discontinued IS NULL OR i.Discontinued = 0) ");
		sql.append(StockSupport.isMedicines(itemClass) ? "AND i.IsMedical = 1 "
				: "AND (i.IsMedical IS NULL OR i.IsMedical = 0) ");
		if (search != null) {
			sql.append("AND (i.ItemName LIKE :s OR i.ItemCode LIKE :s) ");
		}
		if (onlyInStock) {
			if (!ctx.hasStore()) {
				return new ArrayList<>();
			}
			sql.append("AND EXISTS (SELECT 1 FROM t_itemstockentry s WHERE s.FacilityID = :store AND s.ItemID = i.ItemID "
					+ "AND s.QuantityInHand > 0 AND (s.Deleted IS NULL OR s.Deleted = 0) "
					+ "AND (s.ExpiryDate IS NULL OR s.ExpiryDate >= CURDATE())) ");
		}
		sql.append("ORDER BY i.ItemName LIMIT 500");
		Query q = em.createNativeQuery(sql.toString());
		if (search != null) {
			q.setParameter("s", "%" + search + "%");
		}
		if (onlyInStock) {
			q.setParameter("store", ctx.storeId);
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] row = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("itemID", toInt(row[0]));
			m.put("itemCode", row[1]);
			m.put("itemName", row[2]);
			m.put("itemClass", itemClass);
			m.put("uomName", row[3]);
			m.put("strength", row[4]);
			m.put("itemForm", row[5]);
			out.add(m);
		}
		return out;
	}

	/* L6 inventory/getItemBatches: batches with stock at the user's store, FEFO / FIFO */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getItemBatches(StockContext ctx, JsonObject body) {
		Integer itemId = requireInt(body, "itemID");
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : support.batches(ctx.storeId, itemId)) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("batchNo", r[0]);
			m.put("expiryDate", dateStr(r[1]));
			m.put("availableQty", StockSupport.toIntOrZero(r[2]));
			if (ctx.canViewPrice) {
				BigDecimal cost = StockSupport.unitCostOf(r[3], r[4]);
				m.put("unitCost", StockSupport.money(cost));
			}
			m.put("nearExpiry", support.isNearExpiry(toDate(r[1])));
			out.add(m);
		}
		return out;
	}

	/*
	 * L7 inventory/getTransferDestinations: National -> states, districts and blocks;
	 * State -> districts of its own state; District -> blocks / TUs of its own district.
	 * Only locations with an active store are returned.
	 */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getTransferDestinations(StockContext ctx, JsonObject body) {
		String level = normalizeLevel(requireStr(body, "level"));
		Integer parentId = integer(body, "parentID");
		if (StockContext.STATE.equals(level)) {
			if (!ctx.isLevel(StockContext.NATIONAL)) {
				throw StockException.forbidden("Only National can transfer to a State store");
			}
		} else if (StockContext.DISTRICT.equals(level)) {
			if (ctx.isLevel(StockContext.STATE)) {
				if (parentId != null && !parentId.equals(ctx.stateId)) {
					throw StockException.forbidden("A State store can transfer only to districts of its own state");
				}
				parentId = ctx.stateId;
			} else if (!ctx.isLevel(StockContext.NATIONAL)) {
				throw StockException.forbidden(ctx.level + " level cannot transfer to a District store");
			}
			if (parentId == null) {
				throw StockException.invalid("parentID (stateID) is mandatory for District");
			}
		} else {
			if (ctx.isLevel(StockContext.DISTRICT)) {
				if (parentId != null && !parentId.equals(ctx.districtId)) {
					throw StockException.forbidden("A District store can transfer only to blocks / TUs of its own district");
				}
				parentId = ctx.districtId;
			} else if (!ctx.isLevel(StockContext.NATIONAL)) {
				throw StockException.forbidden(ctx.level + " level cannot transfer to a Block / TU store");
			}
			if (parentId == null) {
				throw StockException.invalid("parentID (districtID) is mandatory for Block/TU");
			}
		}
		// locations of the level (all states / districts of a state / blocks of a district), each
		// with its store picked the same way as transfer/save (facility type first)
		String locSql = StockContext.STATE.equals(level)
				? "SELECT s.StateID, s.StateName FROM m_state s ORDER BY s.StateName"
				: StockContext.DISTRICT.equals(level)
						? "SELECT d.DistrictID, d.DistrictName FROM m_district d WHERE d.StateID = :p ORDER BY d.DistrictName"
						: "SELECT b.BlockID, b.BlockName FROM m_districtblock b WHERE b.DistrictID = :p ORDER BY b.BlockName";
		Query q = em.createNativeQuery(locSql);
		if (!StockContext.STATE.equals(level)) {
			q.setParameter("p", parentId);
		}
		@SuppressWarnings("unchecked")
		List<Object[]> locs = q.getResultList();
		List<Object[]> found = support.storesAt(level, StockContext.STATE.equals(level) ? null
				: StockContext.DISTRICT.equals(level) ? parentId : null,
				StockContext.BLOCK.equals(level) ? parentId : null, null, ctx.storeId);
		Map<Integer, Integer> storeOf = new HashMap<>();
		for (Object[] s : found) {
			Integer key = toInt(s[StockContext.STATE.equals(level) ? 1 : StockContext.DISTRICT.equals(level) ? 2 : 3]);
			storeOf.putIfAbsent(key, toInt(s[0]));
		}
		List<Object[]> rows = new ArrayList<>();
		for (Object[] l : locs) {
			Integer store = storeOf.get(toInt(l[0]));
			if (store != null) {
				rows.add(new Object[] { l[0], l[1], store });
			}
		}
		Set<Integer> storeIds = new HashSet<>();
		rows.forEach(r -> storeIds.add(toInt(r[2])));
		Map<Integer, String[]> stores = support.storeLocations(storeIds);
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", toInt(r[0]));
			m.put("name", r[1]);
			m.put("storeID", toInt(r[2]));
			String[] s = stores.get(toInt(r[2]));
			m.put("storeName", s == null ? null : s[0]);
			out.add(m);
		}
		return out;
	}

	/* L8 inventory/getCamps: camps (facilities of camp type) under the user's Block / TU store */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getCamps(StockContext ctx) {
		support.requireLevel(ctx, "issue to a camp", StockContext.BLOCK);
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : campRows(ctx.storeId, null)) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("campID", toInt(r[0]));
			m.put("campName", r[1]);
			out.add(m);
		}
		return out;
	}

	/** Camps under a store; campId narrows to one camp. Rows: [FacilityID, FacilityName]. */
	@SuppressWarnings("unchecked")
	public List<Object[]> campRows(Integer storeId, Integer campId) {
		List<Integer> typeIds = Arrays.stream(campFacilityTypeIds.split(",")).map(String::trim)
				.filter(s -> !s.isEmpty()).map(Integer::valueOf).collect(Collectors.toList());
		StringBuilder sql = new StringBuilder("SELECT f.FacilityID, f.FacilityName FROM m_facility f "
				+ "LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID "
				+ "WHERE f.ParentFacilityID = :store AND (f.Deleted IS NULL OR f.Deleted = 0) ");
		sql.append(typeIds.isEmpty() ? "AND LOWER(t.FacilityTypeName) LIKE '%camp%' " : "AND f.FacilityTypeID IN (:types) ");
		if (campId != null) {
			sql.append("AND f.FacilityID = :camp ");
		}
		sql.append("ORDER BY f.FacilityName");
		Query q = em.createNativeQuery(sql.toString()).setParameter("store", storeId);
		if (!typeIds.isEmpty()) {
			q.setParameter("types", typeIds);
		}
		if (campId != null) {
			q.setParameter("camp", campId);
		}
		return q.getResultList();
	}

	private static String normalizeLevel(String level) {
		String l = level.replaceAll("[\\s/_-]", "").toLowerCase();
		switch (l) {
		case "state":
			return StockContext.STATE;
		case "district":
			return StockContext.DISTRICT;
		case "block":
		case "tu":
		case "blocktu":
			return StockContext.BLOCK;
		default:
			throw StockException.invalid("level must be State, District or Block/TU");
		}
	}

	private static Integer psm(StockContext ctx, JsonObject body) {
		Integer psm = integer(body, "providerServiceMapID");
		return psm != null ? psm : ctx.providerServiceMapId;
	}
}
