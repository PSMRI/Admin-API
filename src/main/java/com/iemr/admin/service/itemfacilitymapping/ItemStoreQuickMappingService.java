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
package com.iemr.admin.service.itemfacilitymapping;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iemr.admin.service.stockmovement.StockSupport;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Item to Store mapping in one screen: pick a store, tick the medicines / consumables it keeps,
 * set the threshold, save once. Works on m_itemfacilitymapping (soft delete with Deleted = 1).
 */
@Service
public class ItemStoreQuickMappingService {

	@PersistenceContext
	private EntityManager em;

	/** Thrown for a wrong request; the controller turns it into statusCode 5000. */
	public static class MappingException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		public MappingException(String message) {
			super(message);
		}
	}

	/* ------------------------------ stores ------------------------------ */

	/** Stores of a service line: m_facility of that ProviderServiceMapID or of its state. */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getStores(JsonObject body) {
		Integer psm = required(body, "providerServiceMapID");
		Integer stateId = toInt(single("SELECT p.StateID FROM m_providerservicemapping p WHERE p.ProviderServiceMapID = :p",
				"p", psm));
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT f.FacilityID, f.FacilityName, f.FacilityCode, t.FacilityTypeName, "
				+ "f.StateID, f.DistrictID, f.BlockID, d.DistrictName, b.BlockName, f.StoreType, f.ProviderServiceMapID "
				+ "FROM m_facility f LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID "
				+ "LEFT JOIN m_district d ON d.DistrictID = f.DistrictID "
				+ "LEFT JOIN m_districtblock b ON b.BlockID = f.BlockID "
				+ "WHERE (f.Deleted IS NULL OR f.Deleted = 0) "
				+ "AND (f.ProviderServiceMapID = :p" + (stateId == null ? "" : " OR f.StateID = :s") + ") "
				+ "ORDER BY f.FacilityName").setParameter("p", psm)
				.setParameter("s", stateId == null ? 0 : stateId).getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : rows) {
			String type = (String) r[3];
			String level = StockSupport.levelFromTypeName(type);
			boolean store = level != null || r[9] != null
					|| (type != null && type.toLowerCase(Locale.ROOT).contains("store"));
			if (!store) {
				continue; // camps and other facilities are not stores
			}
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("facilityID", toInt(r[0]));
			m.put("facilityName", r[1]);
			m.put("facilityCode", r[2]);
			m.put("facilityTypeName", type);
			m.put("level", level);
			m.put("stateID", toInt(r[4]));
			m.put("districtID", toInt(r[5]));
			m.put("blockID", toInt(r[6]));
			m.put("districtName", r[7]);
			m.put("blockName", r[8]);
			m.put("providerServiceMapID", toInt(r[10]));
			out.add(m);
		}
		return out;
	}

	/* ------------------------------ items ------------------------------ */

	/**
	 * Items of the service line with their mapping to the store: mapped, itemFacilityMapID,
	 * thresholdLevel. Filters: itemClass (Medicines / Consumables), itemCategoryID, search.
	 */
	@Transactional(readOnly = true)
	public Map<String, Object> getItems(JsonObject body) {
		Integer psm = required(body, "providerServiceMapID");
		Integer facilityId = required(body, "facilityID");
		requireStore(facilityId);
		Boolean medical = itemClass(str(body, "itemClass"));
		Integer categoryId = toInt(body.get("itemCategoryID"));
		String search = str(body, "search");
		StringBuilder sql = new StringBuilder("SELECT i.ItemID, TRIM(i.ItemCode), TRIM(i.ItemName), i.ItemCategoryID, "
				+ "c.ItemCategoryName, i.IsMedical, "
				+ "(SELECT MAX(m.ItemFacilityMapID) FROM m_itemfacilitymapping m WHERE m.FacilityID = :f "
				+ "  AND m.ItemID = i.ItemID AND (m.Deleted IS NULL OR m.Deleted = 0)) AS MapID, "
				+ "(SELECT MAX(m.ThresholdLevel) FROM m_itemfacilitymapping m WHERE m.FacilityID = :f "
				+ "  AND m.ItemID = i.ItemID AND (m.Deleted IS NULL OR m.Deleted = 0)) AS Threshold "
				+ "FROM m_item i LEFT JOIN m_itemcategory c ON c.ItemCategoryID = i.ItemCategoryID "
				+ "WHERE i.ProviderServiceMapID = :p AND (i.Deleted IS NULL OR i.Deleted = 0) "
				+ "AND (i.Discontinued IS NULL OR i.Discontinued = 0)");
		if (medical != null) {
			sql.append(medical ? " AND i.IsMedical = 1" : " AND (i.IsMedical IS NULL OR i.IsMedical = 0)");
		}
		if (categoryId != null) {
			sql.append(" AND i.ItemCategoryID = :c");
		}
		if (search != null) {
			sql.append(" AND (TRIM(i.ItemName) LIKE :q OR TRIM(i.ItemCode) LIKE :q)");
		}
		sql.append(" ORDER BY TRIM(i.ItemName), i.ItemID");
		Query q = em.createNativeQuery(sql.toString()).setParameter("f", facilityId).setParameter("p", psm);
		if (categoryId != null) {
			q.setParameter("c", categoryId);
		}
		if (search != null) {
			q.setParameter("q", "%" + search + "%");
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = q.getResultList();
		List<Map<String, Object>> items = new ArrayList<>();
		int mapped = 0;
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			Integer mapId = toInt(r[6]);
			m.put("itemID", toInt(r[0]));
			m.put("itemCode", r[1]);
			m.put("itemName", r[2]);
			m.put("itemCategoryID", toInt(r[3]));
			m.put("itemCategoryName", r[4]);
			m.put("itemClass", Boolean.TRUE.equals(toBool(r[5])) ? "Medicines" : "Consumables");
			m.put("mapped", mapId != null);
			m.put("itemFacilityMapID", mapId);
			m.put("thresholdLevel", toInt(r[7]));
			if (mapId != null) {
				mapped++;
			}
			items.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", facilityId);
		res.put("totalItems", items.size());
		res.put("mappedItems", mapped);
		res.put("items", items);
		return res;
	}

	/* ------------------------------ save ------------------------------ */

	/**
	 * Saves the ticks of the screen. items[]: {itemID, mapped, thresholdLevel}. mapped true adds
	 * the mapping (or brings back a removed one) and sets the threshold; mapped false removes it.
	 * An item that still has stock in the store cannot be removed.
	 */
	@Transactional
	public Map<String, Object> save(JsonObject body, String userName) {
		Integer psm = required(body, "providerServiceMapID");
		Integer facilityId = required(body, "facilityID");
		requireStore(facilityId);
		JsonArray arr = body.has("items") && body.get("items").isJsonArray() ? body.getAsJsonArray("items") : null;
		if (arr == null || arr.size() == 0) {
			throw new MappingException("items is mandatory: at least one item to map or remove");
		}
		// items of this service line
		List<Integer> ids = new ArrayList<>();
		for (JsonElement e : arr) {
			Integer id = e.isJsonObject() ? toInt(e.getAsJsonObject().get("itemID")) : null;
			if (id == null) {
				throw new MappingException("Every line needs itemID");
			}
			ids.add(id);
		}
		@SuppressWarnings("unchecked")
		List<Object[]> known = em.createNativeQuery("SELECT i.ItemID, TRIM(i.ItemName) FROM m_item i WHERE i.ItemID IN (:ids) "
				+ "AND i.ProviderServiceMapID = :p AND (i.Deleted IS NULL OR i.Deleted = 0)").setParameter("ids", ids)
				.setParameter("p", psm).getResultList();
		Map<Integer, String> names = new HashMap<>();
		known.forEach(r -> names.put(toInt(r[0]), (String) r[1]));
		for (Integer id : ids) {
			if (!names.containsKey(id)) {
				throw new MappingException("Item " + id + " is not an active item of this service line");
			}
		}
		int added = 0;
		int restored = 0;
		int updated = 0;
		int removed = 0;
		List<String> withStock = new ArrayList<>();
		for (JsonElement e : arr) {
			JsonObject o = e.getAsJsonObject();
			Integer itemId = toInt(o.get("itemID"));
			boolean mapped = !o.has("mapped") || o.get("mapped").isJsonNull() || o.get("mapped").getAsBoolean();
			Integer threshold = toInt(o.get("thresholdLevel"));
			if (threshold != null && threshold < 0) {
				throw new MappingException("thresholdLevel must be 0 or more for " + names.get(itemId));
			}
			Integer active = toInt(single("SELECT MAX(m.ItemFacilityMapID) FROM m_itemfacilitymapping m WHERE m.FacilityID = :f "
					+ "AND m.ItemID = :i AND (m.Deleted IS NULL OR m.Deleted = 0)", "f", facilityId, "i", itemId));
			if (mapped) {
				if (active != null) {
					updated += em.createNativeQuery("UPDATE m_itemfacilitymapping SET ThresholdLevel = :t, ModifiedBy = :u "
							+ "WHERE ItemFacilityMapID = :id AND NOT (ThresholdLevel <=> :t)").setParameter("t", threshold)
							.setParameter("u", userName).setParameter("id", active).executeUpdate();
					continue;
				}
				Integer old = toInt(single("SELECT MAX(m.ItemFacilityMapID) FROM m_itemfacilitymapping m WHERE m.FacilityID = :f "
						+ "AND m.ItemID = :i", "f", facilityId, "i", itemId));
				if (old != null) {
					em.createNativeQuery("UPDATE m_itemfacilitymapping SET Deleted = 0, Status = 'Active', ThresholdLevel = :t, "
							+ "ProviderServiceMapID = :p, ModifiedBy = :u WHERE ItemFacilityMapID = :id")
							.setParameter("t", threshold).setParameter("p", psm).setParameter("u", userName)
							.setParameter("id", old).executeUpdate();
					restored++;
				} else {
					em.createNativeQuery("INSERT INTO m_itemfacilitymapping (FacilityID, ItemID, MappingType, ProviderServiceMapID, "
							+ "Status, ThresholdLevel, Deleted, CreatedBy) VALUES (:f, :i, 'Individual', :p, 'Active', :t, 0, :u)")
							.setParameter("f", facilityId).setParameter("i", itemId).setParameter("p", psm)
							.setParameter("t", threshold).setParameter("u", userName).executeUpdate();
					added++;
				}
			} else if (active != null) {
				Object stock = single("SELECT COALESCE(SUM(s.QuantityInHand), 0) FROM t_itemstockentry s WHERE s.FacilityID = :f "
						+ "AND s.ItemID = :i AND (s.Deleted IS NULL OR s.Deleted = 0)", "f", facilityId, "i", itemId);
				if (stock != null && ((Number) stock).longValue() > 0) {
					withStock.add(names.get(itemId) + " (" + stock + ")");
					continue;
				}
				removed += em.createNativeQuery("UPDATE m_itemfacilitymapping SET Deleted = 1, ModifiedBy = :u "
						+ "WHERE FacilityID = :f AND ItemID = :i AND (Deleted IS NULL OR Deleted = 0)")
						.setParameter("u", userName).setParameter("f", facilityId).setParameter("i", itemId).executeUpdate();
			}
		}
		if (!withStock.isEmpty()) {
			throw new MappingException("These items still have stock in the store and cannot be removed: "
					+ String.join(", ", withStock) + ". Nothing was saved.");
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", facilityId);
		res.put("added", added);
		res.put("restored", restored);
		res.put("thresholdUpdated", updated);
		res.put("removed", removed);
		return res;
	}

	/** m_user.UserName of the caller, for CreatedBy / ModifiedBy. */
	@Transactional(readOnly = true)
	public String userName(Integer userId) {
		Object n = single("SELECT u.UserName FROM m_user u WHERE u.UserID = :u", "u", userId);
		return n == null ? String.valueOf(userId) : n.toString();
	}

	/* ------------------------------ helpers ------------------------------ */

	private void requireStore(Integer facilityId) {
		Object ok = single("SELECT COUNT(*) FROM m_facility f WHERE f.FacilityID = :f AND (f.Deleted IS NULL OR f.Deleted = 0)",
				"f", facilityId);
		if (ok == null || ((Number) ok).longValue() == 0) {
			throw new MappingException("Store " + facilityId + " was not found or is inactive");
		}
	}

	private Object single(String sql, Object... params) {
		Query q = em.createNativeQuery(sql);
		for (int i = 0; i < params.length; i += 2) {
			q.setParameter((String) params[i], params[i + 1]);
		}
		List<?> l = q.getResultList();
		return l.isEmpty() ? null : l.get(0);
	}

	private static Boolean itemClass(String v) {
		if (v == null || v.equalsIgnoreCase("all")) {
			return null;
		}
		String c = v.trim().toLowerCase(Locale.ROOT);
		if (c.startsWith("medicine")) {
			return Boolean.TRUE;
		}
		if (c.startsWith("consumable")) {
			return Boolean.FALSE;
		}
		throw new MappingException("itemClass must be Medicines, Consumables or All");
	}

	private static Integer required(JsonObject body, String key) {
		Integer v = toInt(body.get(key));
		if (v == null) {
			throw new MappingException(key + " is mandatory");
		}
		return v;
	}

	private static String str(JsonObject body, String key) {
		JsonElement e = body.get(key);
		if (e == null || e.isJsonNull()) {
			return null;
		}
		String s = e.getAsString().trim();
		return s.isEmpty() ? null : s;
	}

	private static Integer toInt(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof JsonElement) {
			JsonElement e = (JsonElement) o;
			if (e.isJsonNull()) {
				return null;
			}
			try {
				return e.getAsInt();
			} catch (RuntimeException ex) {
				throw new MappingException("Expected a whole number, got " + e);
			}
		}
		if (o instanceof Number) {
			return ((Number) o).intValue();
		}
		return Integer.valueOf(o.toString().trim());
	}

	private static Boolean toBool(Object o) {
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
		return "1".equals(o.toString()) || "true".equalsIgnoreCase(o.toString());
	}
}
