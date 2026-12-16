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
package com.iemr.admin.repo.indent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Native look-ups the Indent module needs from tables owned by other modules
 * (user mapping, store, item, stock, threshold, asset, inventory movement).
 * Kept in one place so table / column names can be adjusted easily.
 */
@Repository
public class IndentLookupDao {

	@PersistenceContext
	private EntityManager em;

	/* ------------------------------------------------------------------ */
	/* User -> store */
	/* ------------------------------------------------------------------ */

	/**
	 * Inventory store mappings of a user. Rows: [USRMappingID, FacilityID,
	 * ProviderServiceMapID, RoleID, RoleName]. serviceLine (m_servicemaster.ServiceName,
	 * case-insensitive, same rule as AssetUserMappingRepo.findActiveInventoryMappings)
	 * limits rows to the Inventory service line; empty = no filter.
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> findUserStoreMappings(Integer userId, Integer usrMappingId, String serviceLine) {
		// a mapping named explicitly (usrMappingId) is used whatever its service line: stock is held
		// per service line (MMU, StopTB ...), and the UI sends the mapping of the chosen one
		boolean bySvc = usrMappingId == null && serviceLine != null && !serviceLine.isBlank();
		StringBuilder sql = new StringBuilder("SELECT usr.USRMappingID, usr.FacilityID, usr.ProviderServiceMapID, "
				+ "usr.RoleID, r.RoleName FROM m_UserServiceRoleMapping usr LEFT JOIN m_role r ON r.RoleID = usr.RoleID ");
		if (bySvc) {
			sql.append("JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
					+ "JOIN m_servicemaster sm ON sm.ServiceID = psm.ServiceID ");
		}
		sql.append("WHERE usr.UserID = :userId AND usr.Deleted = 0 AND usr.FacilityID IS NOT NULL "
				+ "AND (r.Deleted IS NULL OR r.Deleted = 0)");
		if (bySvc) {
			sql.append(" AND LOWER(sm.ServiceName) = LOWER(:svc) AND (psm.Deleted IS NULL OR psm.Deleted = 0)");
		}
		if (usrMappingId != null) {
			sql.append(" AND usr.USRMappingID = :usrMappingId");
		}
		Query q = em.createNativeQuery(sql.toString());
		q.setParameter("userId", userId);
		if (bySvc) {
			q.setParameter("svc", serviceLine.trim());
		}
		if (usrMappingId != null) {
			q.setParameter("usrMappingId", usrMappingId);
		}
		return q.getResultList();
	}

	/**
	 * Store mappings of a user under one service line / state (ProviderServiceMapID), any
	 * service. Rows as {@link #findUserStoreMappings}.
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> findUserStoreMappingsByPsm(Integer userId, Integer providerServiceMapId) {
		return em.createNativeQuery("SELECT usr.USRMappingID, usr.FacilityID, usr.ProviderServiceMapID, "
				+ "usr.RoleID, r.RoleName FROM m_UserServiceRoleMapping usr LEFT JOIN m_role r ON r.RoleID = usr.RoleID "
				+ "WHERE usr.UserID = :u AND usr.Deleted = 0 AND usr.FacilityID IS NOT NULL "
				+ "AND usr.ProviderServiceMapID = :psm AND (r.Deleted IS NULL OR r.Deleted = 0) "
				+ "ORDER BY usr.USRMappingID").setParameter("u", userId).setParameter("psm", providerServiceMapId)
				.getResultList();
	}

	/**
	 * Stores of a Provider Admin (Provider Admin - Provider Mapping, role 11), for admins
	 * who have no Inventory store mapping: the active facility at each mapped location,
	 * by adminPermissionType - Block Admin: facility of the block; District Admin: district
	 * facility (no block); State Admin: state facility (no district / block); National Admin
	 * or no type: facility with no location. Rows ordered by FacilityID:
	 * [USRMappingID, FacilityID, ProviderServiceMapID, RoleID, adminPermissionType, StateID, DistrictID, BlockID].
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> findAdminStoreMappings(Integer userId) {
		String perm = "LOWER(COALESCE(u.adminPermissionType, ''))";
		// facility type name: "State Store" / "District Store" / "BlockStore" / "National Store" decide the
		// level even when the location columns are filled deeper (e.g. a District store with a BlockID)
		String tn = "LOWER(COALESCE(t.FacilityTypeName, ''))";
		String isBlockAdmin = perm + " LIKE '%block%'";
		String isDistrictAdmin = perm + " LIKE '%district%'";
		String isStateAdmin = perm + " LIKE '%state%'";
		String isNationalAdmin = perm + " NOT LIKE '%block%' AND " + perm + " NOT LIKE '%district%' AND " + perm
				+ " NOT LIKE '%state%'";
		String typedOther = "(" + tn + " LIKE '%national%' OR " + tn + " LIKE '%state%' OR " + tn
				+ " LIKE '%district%' OR " + tn + " LIKE '%block%')";
		return em.createNativeQuery("SELECT usr.USRMappingID, f.FacilityID, usr.ProviderServiceMapID, usr.RoleID, "
				+ "u.adminPermissionType, psm.StateID, usr.DistrictID, usr.Blockid "
				+ "FROM m_userservicerolemapping usr JOIN m_user u ON u.UserID = usr.UserID "
				+ "JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
				+ "JOIN m_facility f ON (f.Deleted IS NULL OR f.Deleted = 0) "
				+ "LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID "
				+ "WHERE usr.UserID = :u AND usr.RoleID = 11 AND usr.Deleted = 0 "
				+ "AND (u.Deleted IS NULL OR u.Deleted = 0) AND ("
				// Block Admin: a facility of the block (a BlockStore type first, see ORDER BY)
				+ "(" + isBlockAdmin + " AND f.BlockID = usr.Blockid AND " + tn + " NOT LIKE '%district%' AND "
				+ tn + " NOT LIKE '%state%' AND " + tn + " NOT LIKE '%national%') "
				// District Admin: "District Store" type in the district, else the district facility with no block
				+ "OR (" + isDistrictAdmin + " AND f.DistrictID = usr.DistrictID AND (" + tn
				+ " LIKE '%district%' OR (f.BlockID IS NULL AND NOT " + typedOther + "))) "
				// State Admin: "State Store" type in the state, else the state facility with no district / block
				+ "OR (" + isStateAdmin + " AND f.StateID = psm.StateID AND (" + tn + " LIKE '%state%' OR "
				+ "(f.DistrictID IS NULL AND f.BlockID IS NULL AND NOT " + typedOther + "))) "
				// National Admin: "National Store" type, else the facility with no location
				+ "OR (" + isNationalAdmin + " AND (" + tn + " LIKE '%national%' OR (f.StateID IS NULL AND "
				+ "f.DistrictID IS NULL AND f.BlockID IS NULL AND NOT " + typedOther + "))) ) "
				// typed store of the admin's level first, so it wins over an untyped facility at the location
				+ "ORDER BY CASE WHEN (" + isBlockAdmin + " AND " + tn + " LIKE '%block%') OR (" + isDistrictAdmin
				+ " AND " + tn + " LIKE '%district%') OR (" + isStateAdmin + " AND " + tn + " LIKE '%state%') OR ("
				+ isNationalAdmin + " AND " + tn + " LIKE '%national%') THEN 0 ELSE 1 END, f.FacilityID, "
				+ "usr.USRMappingID")
				.setParameter("u", userId).getResultList();
	}

	/** All active roles of a user, with or without a store. Rows: [RoleID, RoleName]. */
	@SuppressWarnings("unchecked")
	public List<Object[]> findUserRoles(Integer userId) {
		return em.createNativeQuery("SELECT DISTINCT r.RoleID, r.RoleName FROM m_UserServiceRoleMapping usr "
				+ "JOIN m_role r ON r.RoleID = usr.RoleID WHERE usr.UserID = :u AND usr.Deleted = 0 "
				+ "AND (r.Deleted IS NULL OR r.Deleted = 0)").setParameter("u", userId).getResultList();
	}

	/** The store and every store below it (ParentFacilityID tree). */
	@SuppressWarnings("unchecked")
	public List<Integer> findSelfAndDescendantFacilityIds(Integer facilityId) {
		List<Object> rows = em.createNativeQuery("WITH RECURSIVE t (FacilityID, Depth) AS ("
				+ " SELECT f.FacilityID, 0 FROM m_facility f WHERE f.FacilityID = :id"
				+ " UNION ALL"
				+ " SELECT c.FacilityID, t.Depth + 1 FROM m_facility c JOIN t ON c.ParentFacilityID = t.FacilityID"
				+ " WHERE (c.Deleted IS NULL OR c.Deleted = 0) AND t.Depth < 10"
				+ ") SELECT DISTINCT FacilityID FROM t").setParameter("id", facilityId).getResultList();
		List<Integer> out = new ArrayList<>();
		for (Object o : rows) {
			out.add(toInt(o));
		}
		return out;
	}

	/** Rows: [FacilityID, FacilityName, ParentFacilityID]; scope null = all active stores. */
	@SuppressWarnings("unchecked")
	public List<Object[]> findStores(Collection<Integer> scope) {
		String sql = "SELECT f.FacilityID, f.FacilityName, f.ParentFacilityID FROM m_facility f "
				+ "WHERE (f.Deleted IS NULL OR f.Deleted = 0)" + (scope == null ? "" : " AND f.FacilityID IN (:ids)")
				+ " ORDER BY f.FacilityName";
		Query q = em.createNativeQuery(sql);
		if (scope != null) {
			q.setParameter("ids", scope);
		}
		return q.getResultList();
	}

	/** userId -> full name (First Middle Last, else UserName). */
	@SuppressWarnings("unchecked")
	public Map<Integer, String> findUserFullNames(Collection<Integer> userIds) {
		Map<Integer, String> out = new HashMap<>();
		if (userIds == null || userIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT u.UserID, TRIM(CONCAT_WS(' ', u.FirstName, u.MiddleName, "
				+ "u.LastName)), u.UserName FROM m_user u WHERE u.UserID IN (:ids)").setParameter("ids", userIds)
				.getResultList();
		for (Object[] r : rows) {
			String full = (String) r[1];
			out.put(toInt(r[0]), full == null || full.isBlank() ? (String) r[2] : full.replaceAll("\\s+", " "));
		}
		return out;
	}

	private Boolean allStatesColumn;

	/** True once m_item.IsAllStates exists (STOP-669); only a positive answer is cached. */
	boolean hasAllStatesColumn() {
		if (!Boolean.TRUE.equals(allStatesColumn)) {
			Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS "
					+ "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'm_item' AND COLUMN_NAME = 'IsAllStates'")
					.getSingleResult();
			allStatesColumn = n != null && n.intValue() > 0;
		}
		return allStatesColumn;
	}

	/**
	 * STOP-669: " OR item a is an "All States" item of the same provider and service as one of
	 * :psm", or "" before the column exists. a = the m_item alias.
	 */
	String allStatesOr(String a) {
		if (!hasAllStatesColumn()) {
			return "";
		}
		return " OR (" + a + ".IsAllStates = 1 AND EXISTS (SELECT 1 FROM m_providerservicemapping ap "
				+ "JOIN m_providerservicemapping mp ON mp.ServiceID = ap.ServiceID AND mp.ServiceProviderID = ap.ServiceProviderID "
				+ "WHERE ap.ProviderServiceMapID = " + a + ".ProviderServiceMapID AND mp.ProviderServiceMapID IN (:psm)))";
	}

	/**
	 * Item categories of a service line (ProviderServiceMapID), optionally only
	 * those having active items of a class. Rows: [ItemCategoryID,
	 * ItemCategoryName, ItemCategoryCode, MedicalItemCount, NonMedicalItemCount].
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> findItemCategories(Collection<Integer> providerServiceMapIds, Boolean isMedical) {
		StringBuilder sql = new StringBuilder("SELECT c.ItemCategoryID, c.ItemCategoryName, c.ItemCategoryCode, "
				+ "(SELECT COUNT(*) FROM m_item i WHERE i.ItemCategoryID = c.ItemCategoryID "
				+ "  AND (i.Deleted IS NULL OR i.Deleted = 0) AND i.IsMedical = 1), "
				+ "(SELECT COUNT(*) FROM m_item i WHERE i.ItemCategoryID = c.ItemCategoryID "
				+ "  AND (i.Deleted IS NULL OR i.Deleted = 0) AND (i.IsMedical IS NULL OR i.IsMedical = 0)) "
				+ "FROM m_itemcategory c WHERE (c.Deleted IS NULL OR c.Deleted = 0)");
		boolean byPsm = providerServiceMapIds != null && !providerServiceMapIds.isEmpty();
		if (byPsm) {
			String allStates = allStatesOr("ai");
			sql.append(" AND (c.ProviderServiceMapID IN (:psm)");
			if (!allStates.isEmpty()) {
				// categories of "All States" items saved under another state
				sql.append(" OR EXISTS (SELECT 1 FROM m_item ai WHERE ai.ItemCategoryID = c.ItemCategoryID "
						+ "AND (ai.Deleted IS NULL OR ai.Deleted = 0) AND (1 = 0" + allStates + "))");
			}
			sql.append(")");
		}
		if (isMedical != null) {
			sql.append(isMedical
					? " AND EXISTS (SELECT 1 FROM m_item i WHERE i.ItemCategoryID = c.ItemCategoryID "
							+ "AND (i.Deleted IS NULL OR i.Deleted = 0) AND i.IsMedical = 1)"
					: " AND EXISTS (SELECT 1 FROM m_item i WHERE i.ItemCategoryID = c.ItemCategoryID "
							+ "AND (i.Deleted IS NULL OR i.Deleted = 0) AND (i.IsMedical IS NULL OR i.IsMedical = 0))");
		}
		sql.append(" ORDER BY c.ItemCategoryName");
		Query q = em.createNativeQuery(sql.toString());
		if (byPsm) {
			q.setParameter("psm", providerServiceMapIds);
		}
		return q.getResultList();
	}

	/**
	 * ProviderServiceMapIDs of a service line (m_servicemaster.ServiceName, case-insensitive)
	 * in a state: where the item master of that service line lives.
	 */
	@SuppressWarnings("unchecked")
	public List<Integer> findServiceLinePsms(Integer stateId, String serviceLine) {
		List<Integer> out = new ArrayList<>();
		if (stateId == null || serviceLine == null || serviceLine.isBlank()) {
			return out;
		}
		List<Object> rows = em.createNativeQuery("SELECT p.ProviderServiceMapID FROM m_providerservicemapping p "
				+ "JOIN m_servicemaster s ON s.ServiceID = p.ServiceID "
				+ "WHERE p.StateID = :st AND LOWER(s.ServiceName) = LOWER(:svc) "
				+ "AND (p.Deleted IS NULL OR p.Deleted = 0)")
				.setParameter("st", stateId).setParameter("svc", serviceLine.trim()).getResultList();
		for (Object o : rows) {
			out.add(toInt(o));
		}
		return out;
	}

	/** True when any active item exists under these service lines. */
	public boolean hasItems(Collection<Integer> providerServiceMapIds) {
		Object n = em.createNativeQuery("SELECT COUNT(*) FROM m_item i WHERE (i.ProviderServiceMapID IN (:psm)"
				+ allStatesOr("i") + ") AND (i.Deleted IS NULL OR i.Deleted = 0)").setParameter("psm", providerServiceMapIds)
				.getSingleResult();
		return n != null && ((Number) n).longValue() > 0;
	}

	public Integer findFacilityStateId(Integer facilityId) {
		List<?> rows = em.createNativeQuery("SELECT f.StateID FROM m_facility f WHERE f.FacilityID = :id")
				.setParameter("id", facilityId).getResultList();
		return rows.isEmpty() || rows.get(0) == null ? null : toInt(rows.get(0));
	}

	/**
	 * Location of stores. facilityId -> [StateName, DistrictName, BlockName]
	 * from m_facility.StateID / DistrictID / BlockID.
	 */
	@SuppressWarnings("unchecked")
	public Map<Integer, String[]> findFacilityLocations(Collection<Integer> facilityIds) {
		Map<Integer, String[]> out = new HashMap<>();
		if (facilityIds == null || facilityIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT f.FacilityID, s.StateName, d.DistrictName, b.BlockName "
				+ "FROM m_facility f LEFT JOIN m_state s ON s.StateID = f.StateID "
				+ "LEFT JOIN m_district d ON d.DistrictID = f.DistrictID "
				+ "LEFT JOIN m_districtblock b ON b.BlockID = f.BlockID WHERE f.FacilityID IN (:ids)")
				.setParameter("ids", facilityIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), new String[] { (String) r[1], (String) r[2], (String) r[3] });
		}
		return out;
	}

	/** facilityId -> [StateID, DistrictID, BlockID]. */
	@SuppressWarnings("unchecked")
	public Map<Integer, Integer[]> findFacilityLocationIds(Collection<Integer> facilityIds) {
		Map<Integer, Integer[]> out = new HashMap<>();
		if (facilityIds == null || facilityIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT f.FacilityID, f.StateID, f.DistrictID, f.BlockID "
				+ "FROM m_facility f WHERE f.FacilityID IN (:ids)").setParameter("ids", facilityIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), new Integer[] { toInt(r[1]), toInt(r[2]), toInt(r[3]) });
		}
		return out;
	}

	/** Stores located in a state / district / block (any combination). */
	@SuppressWarnings("unchecked")
	public List<Integer> findFacilityIdsByLocation(Integer stateId, Integer districtId, Integer blockId) {
		StringBuilder sql = new StringBuilder("SELECT f.FacilityID FROM m_facility f WHERE 1 = 1");
		if (stateId != null) {
			sql.append(" AND f.StateID = :s");
		}
		if (districtId != null) {
			sql.append(" AND f.DistrictID = :d");
		}
		if (blockId != null) {
			sql.append(" AND f.BlockID = :b");
		}
		Query q = em.createNativeQuery(sql.toString());
		if (stateId != null) {
			q.setParameter("s", stateId);
		}
		if (districtId != null) {
			q.setParameter("d", districtId);
		}
		if (blockId != null) {
			q.setParameter("b", blockId);
		}
		List<Object> rows = q.getResultList();
		List<Integer> out = new ArrayList<>();
		rows.forEach(o -> out.add(toInt(o)));
		return out;
	}

	@SuppressWarnings("unchecked")
	public List<String> findAssetTypes() {
		List<Object> rows = em.createNativeQuery("SELECT DISTINCT c.AssetType FROM m_asset_category c "
				+ "WHERE c.Deleted = 0 AND c.Status = 'Active' ORDER BY c.AssetType").getResultList();
		List<String> out = new ArrayList<>();
		rows.forEach(o -> out.add((String) o));
		return out;
	}

	/** assetId (t_asset_unit) -> AssetCategoryID. */
	@SuppressWarnings("unchecked")
	public Map<Integer, Integer> findAssetUnitCategories(Collection<Integer> assetIds) {
		Map<Integer, Integer> out = new HashMap<>();
		if (assetIds == null || assetIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT u.AssetID, u.AssetCategoryID FROM t_asset_unit u "
				+ "WHERE u.AssetID IN (:ids)").setParameter("ids", assetIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), toInt(r[1]));
		}
		return out;
	}

	/** Row: [FacilityID, FacilityName, FacilityCode, ParentFacilityID, ProviderServiceMapID] or null. */
	@SuppressWarnings("unchecked")
	public Object[] findFacility(Integer facilityId) {
		List<Object[]> rows = em.createNativeQuery("SELECT f.FacilityID, f.FacilityName, f.FacilityCode, "
				+ "f.ParentFacilityID, f.ProviderServiceMapID FROM m_facility f "
				+ "WHERE f.FacilityID = :id AND (f.Deleted IS NULL OR f.Deleted = 0)")
				.setParameter("id", facilityId).getResultList();
		return rows.isEmpty() ? null : rows.get(0);
	}

	@SuppressWarnings("unchecked")
	public Map<Integer, String> findFacilityNames(Collection<Integer> facilityIds) {
		Map<Integer, String> out = new HashMap<>();
		if (facilityIds == null || facilityIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em
				.createNativeQuery("SELECT f.FacilityID, f.FacilityName FROM m_facility f WHERE f.FacilityID IN (:ids)")
				.setParameter("ids", facilityIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), (String) r[1]);
		}
		return out;
	}

	/** m_user.adminPermissionType (Block / District / State / National Admin), or null. */
	public String findAdminPermissionType(Integer userId) {
		if (userId == null) {
			return null;
		}
		List<?> rows = em.createNativeQuery("SELECT u.adminPermissionType FROM m_user u WHERE u.UserID = :id")
				.setParameter("id", userId).getResultList();
		return rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).toString();
	}

	/** Full name of a user (First Middle Last), falling back to UserName; null if not found. */
	@SuppressWarnings("unchecked")
	public String findUserFullName(Integer userId) {
		if (userId == null) {
			return null;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT TRIM(CONCAT_WS(' ', u.FirstName, u.MiddleName, u.LastName)), "
				+ "u.UserName FROM m_user u WHERE u.UserID = :id").setParameter("id", userId).getResultList();
		if (rows.isEmpty()) {
			return null;
		}
		String full = (String) rows.get(0)[0];
		return full == null || full.isBlank() ? (String) rows.get(0)[1] : full.replaceAll("\\s+", " ");
	}

	/* ------------------------------------------------------------------ */
	/* Stock and threshold */
	/* ------------------------------------------------------------------ */

	/** Usable (non-expired, not deleted) quantity in hand for one item in one store. */
	public int getItemStock(Integer facilityId, Integer itemId) {
		Object v = em.createNativeQuery("SELECT COALESCE(SUM(s.QuantityInHand), 0) FROM t_itemstockentry s "
				+ "WHERE s.FacilityID = :f AND s.ItemID = :i AND (s.Deleted IS NULL OR s.Deleted = 0) "
				+ "AND (s.ExpiryDate IS NULL OR s.ExpiryDate >= CURDATE())").setParameter("f", facilityId)
				.setParameter("i", itemId).getSingleResult();
		return toIntOrZero(v);
	}

	/**
	 * Per item: [batchNo, expiry yyyy-MM-dd] of the soonest-expiring, not-expired batch with stock in the store
	 * (smart suggestions: "Send batch B-221 first" on Approve Indent).
	 */
	public Map<Integer, String[]> findEarliestExpiry(Integer facilityId, Collection<Integer> itemIds) {
		Map<Integer, String[]> out = new HashMap<>();
		if (facilityId == null || itemIds == null || itemIds.isEmpty()) {
			return out;
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT s.ItemID, s.BatchNo, DATE_FORMAT(s.ExpiryDate, '%Y-%m-%d') "
				+ "FROM t_itemstockentry s WHERE s.FacilityID = :f AND s.ItemID IN (:i) AND (s.Deleted IS NULL OR "
				+ "s.Deleted = 0) AND s.QuantityInHand > 0 AND s.ExpiryDate >= CURDATE() "
				+ "ORDER BY s.ItemID, s.ExpiryDate, s.ItemStockEntryID").setParameter("f", facilityId)
				.setParameter("i", itemIds).getResultList();
		for (Object[] r : rows) {
			out.putIfAbsent(toInt(r[0]), new String[] { (String) r[1], (String) r[2] });
		}
		return out;
	}

	/** Threshold (min) level from Item-to-Store mapping, or null when not configured. */
	public Integer getItemThreshold(Integer facilityId, Integer itemId) {
		Object v = em.createNativeQuery("SELECT MAX(m.ThresholdLevel) FROM m_itemfacilitymapping m "
				+ "WHERE m.FacilityID = :f AND m.ItemID = :i AND (m.Deleted IS NULL OR m.Deleted = 0)")
				.setParameter("f", facilityId).setParameter("i", itemId).getSingleResult();
		return v == null ? null : toInt(v);
	}

	/** Active asset units held by a store for a category (and model, when given). */
	public int getAssetStock(Integer facilityId, Integer assetCategoryId, String model) {
		StringBuilder sql = new StringBuilder("SELECT COUNT(u.AssetID) FROM t_asset_unit u "
				+ "JOIN t_asset_entry e ON e.AssetEntryID = u.AssetEntryID "
				+ "WHERE e.FacilityID = :f AND u.AssetCategoryID = :c AND u.Status = 'Active'");
		if (model != null && !model.isBlank()) {
			sql.append(" AND e.Model = :m");
		}
		Query q = em.createNativeQuery(sql.toString()).setParameter("f", facilityId).setParameter("c",
				assetCategoryId);
		if (model != null && !model.isBlank()) {
			q.setParameter("m", model.trim());
		}
		return toIntOrZero(q.getSingleResult());
	}

	/* ------------------------------------------------------------------ */
	/* Masters */
	/* ------------------------------------------------------------------ */

	/** itemId -> [ItemID, ItemName, ItemCode, IsMedical, Deleted, ItemCategoryName]. */
	@SuppressWarnings("unchecked")
	public Map<Integer, Object[]> findItems(Collection<Integer> itemIds) {
		Map<Integer, Object[]> out = new HashMap<>();
		if (itemIds == null || itemIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery(
				"SELECT i.ItemID, i.ItemName, i.ItemCode, i.IsMedical, i.Deleted, c.ItemCategoryName FROM m_item i "
				+ "LEFT JOIN m_itemcategory c ON c.ItemCategoryID = i.ItemCategoryID WHERE i.ItemID IN (:ids)")
				.setParameter("ids", itemIds).getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), r);
		}
		return out;
	}

	/** assetCategoryId -> [AssetCategoryID, AssetType, AssetName, Status, Deleted, AssetCode]. */
	@SuppressWarnings("unchecked")
	public Map<Integer, Object[]> findAssetCategories(Collection<Integer> ids) {
		Map<Integer, Object[]> out = new HashMap<>();
		if (ids == null || ids.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT c.AssetCategoryID, c.AssetType, c.AssetName, c.Status, "
				+ "c.Deleted, c.AssetCode FROM m_asset_category c WHERE c.AssetCategoryID IN (:ids)").setParameter("ids", ids)
				.getResultList();
		for (Object[] r : rows) {
			out.put(toInt(r[0]), r);
		}
		return out;
	}

	/**
	 * Item dropdown for the requesting store. Rows: [ItemID, ItemName, ItemCode,
	 * IsMedical, ItemCategoryID, ItemCategoryName, CurrentStock, ThresholdLevel].
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> searchItemsForStore(Integer facilityId, Collection<Integer> providerServiceMapIds,
			Boolean isMedical, Integer itemCategoryId, String search) {
		boolean byPsm = providerServiceMapIds != null && !providerServiceMapIds.isEmpty();
		StringBuilder sql = new StringBuilder("SELECT i.ItemID, TRIM(i.ItemName), TRIM(i.ItemCode), i.IsMedical, "
				+ "i.ItemCategoryID, c.ItemCategoryName, "
				+ "(SELECT COALESCE(SUM(s.QuantityInHand), 0) FROM t_itemstockentry s WHERE s.FacilityID = :f "
				+ "  AND s.ItemID = i.ItemID AND (s.Deleted IS NULL OR s.Deleted = 0) "
				+ "  AND (s.ExpiryDate IS NULL OR s.ExpiryDate >= CURDATE())) AS CurrentStock, "
				+ "(SELECT MAX(m.ThresholdLevel) FROM m_itemfacilitymapping m WHERE m.FacilityID = :f "
				+ "  AND m.ItemID = i.ItemID AND (m.Deleted IS NULL OR m.Deleted = 0)) AS ThresholdLevel "
				+ "FROM m_item i LEFT JOIN m_itemcategory c ON c.ItemCategoryID = i.ItemCategoryID "
				+ "WHERE (i.Deleted IS NULL OR i.Deleted = 0) AND (i.Discontinued IS NULL OR i.Discontinued = 0)");
		if (byPsm) {
			sql.append(" AND (i.ProviderServiceMapID IN (:psm)").append(allStatesOr("i")).append(")");
		}
		if (isMedical != null) {
			sql.append(" AND i.IsMedical = :med");
		}
		if (itemCategoryId != null) {
			sql.append(" AND i.ItemCategoryID = :cat");
		}
		if (search != null && !search.isBlank()) {
			sql.append(" AND (TRIM(i.ItemName) LIKE :q OR TRIM(i.ItemCode) LIKE :q)");
		}
		sql.append(" ORDER BY TRIM(i.ItemName), i.ItemID LIMIT 500");

		Query q = em.createNativeQuery(sql.toString()).setParameter("f", facilityId);
		if (byPsm) {
			q.setParameter("psm", providerServiceMapIds);
		}
		if (isMedical != null) {
			q.setParameter("med", isMedical);
		}
		if (itemCategoryId != null) {
			q.setParameter("cat", itemCategoryId);
		}
		if (search != null && !search.isBlank()) {
			q.setParameter("q", "%" + search.trim() + "%");
		}
		return q.getResultList();
	}

	/**
	 * Asset dropdown. Rows: [AssetCategoryID, AssetType, AssetCode, AssetName,
	 * CurrentStock (active units in this store)].
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> searchAssetsForStore(Integer facilityId, String assetType, String search) {
		StringBuilder sql = new StringBuilder("SELECT c.AssetCategoryID, c.AssetType, c.AssetCode, c.AssetName, "
				+ "(SELECT COUNT(u.AssetID) FROM t_asset_unit u JOIN t_asset_entry e ON e.AssetEntryID = u.AssetEntryID "
				+ "  WHERE e.FacilityID = :f AND u.AssetCategoryID = c.AssetCategoryID AND u.Status = 'Active') AS CurrentStock "
				+ "FROM m_asset_category c WHERE c.Deleted = 0 AND c.Status = 'Active'");
		if (assetType != null && !assetType.isBlank()) {
			sql.append(" AND c.AssetType = :t");
		}
		if (search != null && !search.isBlank()) {
			sql.append(" AND (c.AssetName LIKE :q OR c.AssetCode LIKE :q)");
		}
		sql.append(" ORDER BY c.AssetType, c.AssetName");
		Query q = em.createNativeQuery(sql.toString()).setParameter("f", facilityId);
		if (assetType != null && !assetType.isBlank()) {
			q.setParameter("t", assetType.trim());
		}
		if (search != null && !search.isBlank()) {
			q.setParameter("q", "%" + search.trim() + "%");
		}
		return q.getResultList();
	}

	/** assetCategoryId -> distinct models recorded in Asset Entry. */
	@SuppressWarnings("unchecked")
	public Map<Integer, List<String>> findAssetModels(Collection<Integer> assetCategoryIds) {
		Map<Integer, List<String>> out = new LinkedHashMap<>();
		if (assetCategoryIds == null || assetCategoryIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createNativeQuery("SELECT DISTINCT e.AssetCategoryID, e.Model FROM t_asset_entry e "
				+ "WHERE e.AssetCategoryID IN (:ids) AND e.Model IS NOT NULL ORDER BY e.Model")
				.setParameter("ids", assetCategoryIds).getResultList();
		for (Object[] r : rows) {
			out.computeIfAbsent(toInt(r[0]), k -> new ArrayList<>()).add((String) r[1]);
		}
		return out;
	}

	/* ------------------------------------------------------------------ */
	/* Fulfilment from transfers */
	/* ------------------------------------------------------------------ */

	/**
	 * Transferred quantity against an indent, read with a locking read (LOCK IN SHARE
	 * MODE) so it always sees the latest committed transfers, whatever the
	 * transaction's snapshot. Rows: [IndentItemID, ItemID, AssetCategoryID, Qty].
	 * Lines saved with IndentItemID are attributed to that indent line; older lines
	 * (IndentItemID null) are attributed by item / asset category.
	 */
	@SuppressWarnings("unchecked")
	public List<Object[]> sumTransferred(Integer indentId) {
		return em.createNativeQuery("SELECT l.IndentItemID, l.ItemID, u.AssetCategoryID, "
				+ "SUM(CASE WHEN l.AssetID IS NOT NULL THEN COALESCE(l.TransferredQuantity, 1) "
				+ "ELSE COALESCE(l.TransferredQuantity, 0) END) "
				+ "FROM t_inventory_movement m JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID "
				+ "LEFT JOIN t_asset_unit u ON u.AssetID = l.AssetID "
				+ "WHERE m.AgainstIndentID = :id AND m.MovementType = 'TRANSFER' AND m.Deleted = 0 AND l.Deleted = 0 "
				+ "AND m.Status NOT IN ('Draft', 'Cancelled') "
				+ "GROUP BY l.IndentItemID, l.ItemID, u.AssetCategoryID LOCK IN SHARE MODE")
				.setParameter("id", indentId).getResultList();
	}

	/* ------------------------------------------------------------------ */
	/* Indent number sequence (atomic, per calendar year) */
	/* ------------------------------------------------------------------ */

	/** Must be called inside a transaction. */
	public long nextIndentSequence(int year) {
		em.createNativeQuery("INSERT INTO t_indent_sequence (SeqYear, LastValue) VALUES (:y, 0) "
				+ "ON DUPLICATE KEY UPDATE SeqYear = SeqYear").setParameter("y", year).executeUpdate();
		em.createNativeQuery("UPDATE t_indent_sequence SET LastValue = LAST_INSERT_ID(LastValue + 1) WHERE SeqYear = :y")
				.setParameter("y", year).executeUpdate();
		Object v = em.createNativeQuery("SELECT LAST_INSERT_ID()").getSingleResult();
		return ((Number) v).longValue();
	}

	/* ------------------------------------------------------------------ */

	public static Integer toInt(Object o) {
		if (o == null) {
			return null;
		}
		if (o instanceof Number) {
			return ((Number) o).intValue();
		}
		return Integer.valueOf(o.toString());
	}

	public static int toIntOrZero(Object o) {
		Integer v = toInt(o);
		return v == null ? 0 : v;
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
		return "1".equals(o.toString()) || "true".equalsIgnoreCase(o.toString());
	}
}
