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
package com.iemr.admin.service.provideronboard;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Raise Indent: who am I, which locations / stores do I manage, and to which admin
 * (and store) one level above I raise an indent, based on Provider Admin - Provider
 * Mapping (role 11 rows of m_userservicerolemapping) and the admin's adminPermissionType.
 *
 * Block Admin    -> District Admin(s) mapped to the same district
 * District Admin -> State Admin(s) mapped to the same state
 * State Admin    -> National Admin(s) (or admins with no type) mapped to the same state
 * National Admin -> none (top level)
 *
 * Store of an admin: first the user's own store mappings (m_userservicerolemapping rows
 * with FacilityID); if none, the facilities at the admin's mapped location level.
 */
@Service
public class AdminIndentHierarchyService {

	private static final Logger logger = LoggerFactory.getLogger(AdminIndentHierarchyService.class);

	private static final int PROVIDER_ADMIN_ROLE_ID = 11;

	public static final String LEVEL_NATIONAL = "national";
	public static final String LEVEL_STATE = "state";
	public static final String LEVEL_DISTRICT = "district";
	public static final String LEVEL_BLOCK = "block";

	@PersistenceContext
	private EntityManager em;

	@Transactional(readOnly = true)
	public Map<String, Object> getIndentHierarchy(Integer userID, Integer serviceID) {
		Map<String, Object> user = findUser(userID);
		if (user == null) {
			throw new IllegalArgumentException("User not found: " + userID);
		}
		String level = levelOf((String) user.get("adminPermissionType"));

		List<Map<String, Object>> myLocations = findLocations(List.of(userID), serviceID, null, null);
		Map<String, Object> result = new LinkedHashMap<>(user);
		result.put("level", level);
		result.put("locations", myLocations);
		result.put("stores", findStores(userID, level, myLocations));

		Map<String, Object> raiseTo = new LinkedHashMap<>();
		String parentLevel = parentLevelOf(level);
		raiseTo.put("level", parentLevel);
		List<Map<String, Object>> parentAdmins = new ArrayList<>();
		if (parentLevel != null && !myLocations.isEmpty()) {
			Set<Integer> serviceIDs = collect(myLocations, "serviceID");
			Set<Integer> stateIDs = collect(myLocations, "stateID");
			Set<Integer> districtIDs = collect(myLocations, "districtID");
			List<Integer> parentUserIDs = LEVEL_DISTRICT.equals(parentLevel)
					? findParentAdmins(parentLevel, serviceIDs, null, districtIDs, userID)
					: findParentAdmins(parentLevel, serviceIDs, stateIDs, null, userID);
			for (Integer parentID : parentUserIDs) {
				Map<String, Object> admin = findUser(parentID);
				if (admin == null) {
					continue;
				}
				// only the parent's locations that cover mine
				List<Map<String, Object>> parentLocations = findLocations(List.of(parentID), null,
						LEVEL_DISTRICT.equals(parentLevel) ? null : stateIDs,
						LEVEL_DISTRICT.equals(parentLevel) ? districtIDs : null);
				parentLocations.removeIf(l -> !serviceIDs.contains(l.get("serviceID")));
				admin.put("level", parentLevel);
				admin.put("locations", parentLocations);
				admin.put("stores", findStores(parentID, parentLevel, parentLocations));
				parentAdmins.add(admin);
			}
		}
		raiseTo.put("admins", parentAdmins);
		result.put("raiseIndentTo", parentLevel == null ? null : raiseTo);
		return result;
	}

	public static String levelOf(String adminPermissionType) {
		String p = adminPermissionType == null ? "" : adminPermissionType.toLowerCase();
		if (p.contains("block")) {
			return LEVEL_BLOCK;
		}
		if (p.contains("district")) {
			return LEVEL_DISTRICT;
		}
		if (p.contains("state")) {
			return LEVEL_STATE;
		}
		return LEVEL_NATIONAL;
	}

	private static String parentLevelOf(String level) {
		switch (level) {
		case LEVEL_BLOCK:
			return LEVEL_DISTRICT;
		case LEVEL_DISTRICT:
			return LEVEL_STATE;
		case LEVEL_STATE:
			return LEVEL_NATIONAL;
		default:
			return null;
		}
	}

	private Map<String, Object> findUser(Integer userID) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT u.UserID, u.FirstName, u.LastName, u.UserName, "
				+ "u.adminPermissionType FROM m_user u WHERE u.UserID = :id").setParameter("id", userID)
				.getResultList();
		if (rows.isEmpty()) {
			return null;
		}
		Object[] r = rows.get(0);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("userID", toInt(r[0]));
		m.put("firstName", r[1]);
		m.put("lastName", r[2]);
		m.put("userName", r[3]);
		m.put("adminPermissionType", r[4]);
		return m;
	}

	/* active provider admin location rows of the given users, optionally narrowed */
	private List<Map<String, Object>> findLocations(Collection<Integer> userIDs, Integer serviceID,
			Collection<Integer> stateIDs, Collection<Integer> districtIDs) {
		StringBuilder sql = new StringBuilder("SELECT usr.USRMappingID, usr.ProviderServiceMapID, psm.ServiceID, "
				+ "sm.ServiceName, psm.StateID, st.StateName, usr.DistrictID, d.DistrictName, usr.Blockid, usr.BlockName "
				+ "FROM m_userservicerolemapping usr "
				+ "JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
				+ "LEFT JOIN m_servicemaster sm ON sm.ServiceID = psm.ServiceID "
				+ "LEFT JOIN m_state st ON st.StateID = psm.StateID "
				+ "LEFT JOIN m_district d ON d.DistrictID = usr.DistrictID "
				+ "WHERE usr.UserID IN (:userIDs) AND usr.RoleID = :role AND usr.Deleted = false ");
		if (serviceID != null) {
			sql.append("AND psm.ServiceID = :serviceID ");
		}
		if (stateIDs != null) {
			sql.append("AND psm.StateID IN (:stateIDs) ");
		}
		if (districtIDs != null) {
			sql.append("AND usr.DistrictID IN (:districtIDs) ");
		}
		sql.append("ORDER BY sm.ServiceName, st.StateName, d.DistrictName, usr.BlockName");
		Query q = em.createNativeQuery(sql.toString()).setParameter("userIDs", userIDs)
				.setParameter("role", PROVIDER_ADMIN_ROLE_ID);
		if (serviceID != null) {
			q.setParameter("serviceID", serviceID);
		}
		if (stateIDs != null) {
			q.setParameter("stateIDs", emptyGuard(stateIDs));
		}
		if (districtIDs != null) {
			q.setParameter("districtIDs", emptyGuard(districtIDs));
		}
		@SuppressWarnings("unchecked")
		List<Object[]> rows = q.getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("uSRMappingID", toInt(r[0]));
			m.put("providerServiceMapID", toInt(r[1]));
			m.put("serviceID", toInt(r[2]));
			m.put("serviceName", r[3]);
			m.put("stateID", toInt(r[4]));
			m.put("stateName", r[5]);
			m.put("districtID", toInt(r[6]));
			m.put("districtName", r[7]);
			m.put("blockID", toInt(r[8]));
			m.put("blockName", r[9]);
			out.add(m);
		}
		return out;
	}

	/* admins of the parent level whose mapping covers my state(s) / district(s) */
	private List<Integer> findParentAdmins(String parentLevel, Collection<Integer> serviceIDs,
			Collection<Integer> stateIDs, Collection<Integer> districtIDs, Integer excludeUserID) {
		StringBuilder sql = new StringBuilder("SELECT DISTINCT usr.UserID FROM m_userservicerolemapping usr "
				+ "JOIN m_user u ON u.UserID = usr.UserID "
				+ "JOIN m_providerservicemapping psm ON psm.ProviderServiceMapID = usr.ProviderServiceMapID "
				+ "WHERE usr.RoleID = :role AND usr.Deleted = false AND (u.Deleted IS NULL OR u.Deleted = false) "
				+ "AND usr.UserID <> :me AND psm.ServiceID IN (:serviceIDs) ");
		if (LEVEL_NATIONAL.equals(parentLevel)) {
			sql.append("AND (u.adminPermissionType IS NULL OR u.adminPermissionType = '' "
					+ "OR LOWER(u.adminPermissionType) LIKE '%national%') ");
		} else {
			sql.append("AND LOWER(u.adminPermissionType) LIKE :permission ");
		}
		if (districtIDs != null) {
			sql.append("AND usr.DistrictID IN (:districtIDs) ");
		} else {
			sql.append("AND psm.StateID IN (:stateIDs) ");
		}
		Query q = em.createNativeQuery(sql.toString()).setParameter("role", PROVIDER_ADMIN_ROLE_ID)
				.setParameter("me", excludeUserID).setParameter("serviceIDs", emptyGuard(serviceIDs));
		if (!LEVEL_NATIONAL.equals(parentLevel)) {
			q.setParameter("permission", "%" + parentLevel + "%");
		}
		if (districtIDs != null) {
			q.setParameter("districtIDs", emptyGuard(districtIDs));
		} else {
			q.setParameter("stateIDs", emptyGuard(stateIDs));
		}
		@SuppressWarnings("unchecked")
		List<Object> rows = q.getResultList();
		List<Integer> ids = new ArrayList<>();
		for (Object o : rows) {
			ids.add(toInt(o));
		}
		return ids;
	}

	/* user's own store mappings; if none, facilities at the mapped location level */
	private List<Map<String, Object>> findStores(Integer userID, String level, List<Map<String, Object>> locations) {
		List<Map<String, Object>> stores = new ArrayList<>();
		try {
			@SuppressWarnings("unchecked")
			List<Object[]> own = em.createNativeQuery("SELECT DISTINCT f.FacilityID, f.FacilityName, f.FacilityCode, "
					+ "f.StateID, f.DistrictID, f.BlockID FROM m_userservicerolemapping usr "
					+ "JOIN m_facility f ON f.FacilityID = usr.FacilityID "
					+ "WHERE usr.UserID = :id AND usr.Deleted = false AND usr.FacilityID IS NOT NULL "
					+ "AND (f.Deleted IS NULL OR f.Deleted = false) ORDER BY f.FacilityName")
					.setParameter("id", userID).getResultList();
			for (Object[] r : own) {
				stores.add(store(r, "USER_MAPPING"));
			}
			if (!stores.isEmpty() || locations.isEmpty() || LEVEL_NATIONAL.equals(level)) {
				return stores;
			}
			// the store of the level: a facility typed "District Store" / "State Store" / "BlockStore"
			// counts even when its location columns go deeper (e.g. a District store with a BlockID)
			String tn = "LOWER(COALESCE(t.FacilityTypeName, ''))";
			String typedOther = "(" + tn + " LIKE '%national%' OR " + tn + " LIKE '%state%' OR " + tn
					+ " LIKE '%district%' OR " + tn + " LIKE '%block%')";
			String where;
			Collection<Integer> ids;
			if (LEVEL_BLOCK.equals(level)) {
				where = "f.BlockID IN (:ids) AND " + tn + " NOT LIKE '%district%' AND " + tn
						+ " NOT LIKE '%state%' AND " + tn + " NOT LIKE '%national%'";
				ids = collect(locations, "blockID");
			} else if (LEVEL_DISTRICT.equals(level)) {
				where = "f.DistrictID IN (:ids) AND (" + tn + " LIKE '%district%' OR (f.BlockID IS NULL AND NOT "
						+ typedOther + "))";
				ids = collect(locations, "districtID");
			} else {
				where = "f.StateID IN (:ids) AND (" + tn + " LIKE '%state%' OR (f.DistrictID IS NULL AND "
						+ "f.BlockID IS NULL AND NOT " + typedOther + "))";
				ids = collect(locations, "stateID");
			}
			if (ids.isEmpty()) {
				return stores;
			}
			@SuppressWarnings("unchecked")
			List<Object[]> byLocation = em.createNativeQuery("SELECT f.FacilityID, f.FacilityName, f.FacilityCode, "
					+ "f.StateID, f.DistrictID, f.BlockID FROM m_facility f "
					+ "LEFT JOIN m_facilitytype t ON t.FacilityTypeID = f.FacilityTypeID WHERE " + where
					+ " AND (f.Deleted IS NULL OR f.Deleted = false) ORDER BY f.FacilityName")
					.setParameter("ids", ids).getResultList();
			for (Object[] r : byLocation) {
				stores.add(store(r, "LOCATION"));
			}
		} catch (Exception e) {
			// stores are extra information; never fail the whole response for them
			logger.error("finding stores for user " + userID + " failed: " + e.getMessage(), e);
		}
		return stores;
	}

	private Map<String, Object> store(Object[] r, String source) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("facilityID", toInt(r[0]));
		m.put("storeName", r[1]);
		m.put("facilityCode", r[2]);
		m.put("stateID", toInt(r[3]));
		m.put("districtID", toInt(r[4]));
		m.put("blockID", toInt(r[5]));
		m.put("source", source);
		return m;
	}

	private static Set<Integer> collect(List<Map<String, Object>> rows, String key) {
		Set<Integer> out = new HashSet<>();
		for (Map<String, Object> r : rows) {
			if (r.get(key) != null) {
				out.add((Integer) r.get(key));
			}
		}
		return out;
	}

	private static Collection<Integer> emptyGuard(Collection<Integer> ids) {
		// IN () is invalid SQL; -1 never matches a real id
		return (ids == null || ids.isEmpty()) ? List.of(-1) : ids;
	}

	private static Integer toInt(Object o) {
		return o == null ? null : ((Number) o).intValue();
	}
}
