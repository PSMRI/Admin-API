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
package com.iemr.admin.service.employeemaster;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.iemr.admin.data.employeemaster.M_UserServiceRoleMapping2;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * STOP-673 / BRD 2.2.H: a Work Location Mapping under the Inventory service line needs an
 * active store at its location. The store is filled in by the server (read-only on screen):
 * Block / TU mapped -> store of the block; District -> district store (no block); State ->
 * state store (no district / block); no location -> National store (no state). A mapping
 * whose location has no active store is refused. Mappings of other service lines are not
 * touched.
 */
@Component
public class InventoryMappingStoreGuard {

	@PersistenceContext
	private EntityManager em;

	@Value("${inventory.indent.service-line:Inventory}")
	private String inventoryServiceLine;

	public void apply(List<M_UserServiceRoleMapping2> mappings) {
		if (mappings == null) {
			return;
		}
		for (M_UserServiceRoleMapping2 m : mappings) {
			if (m == null || Boolean.TRUE.equals(m.getDeleted()) || !isInventory(m.getProviderServiceMapID())) {
				continue;
			}
			if (m.getFacilityID() != null) {
				if (!isActiveStore(m.getFacilityID())) {
					throw new IllegalArgumentException("Store " + m.getFacilityID()
							+ " is not an active store. Choose a location that has an active Inventory store.");
				}
				continue;
			}
			Integer store = storeOfLocation(m.getStateID(), m.getDistrictID(), m.getBlockID(),
					m.getProviderServiceMapID());
			if (store == null) {
				throw new IllegalArgumentException("No active Inventory store at " + locationText(m)
						+ ". Create the store for this location first (Store Mapping), then map the user.");
			}
			m.setFacilityID(store);
		}
	}

	private boolean isInventory(Integer psm) {
		if (psm == null || inventoryServiceLine == null || inventoryServiceLine.isBlank()) {
			return false;
		}
		Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM m_providerservicemapping psm "
				+ "JOIN m_servicemaster sm ON sm.ServiceID = psm.ServiceID WHERE psm.ProviderServiceMapID = :p "
				+ "AND LOWER(sm.ServiceName) = LOWER(:s)").setParameter("p", psm)
				.setParameter("s", inventoryServiceLine.trim()).getSingleResult();
		return n != null && n.intValue() > 0;
	}

	private boolean isActiveStore(Integer facilityId) {
		Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM m_facility f WHERE f.FacilityID = :f "
				+ "AND (f.Deleted IS NULL OR f.Deleted = 0)").setParameter("f", facilityId).getSingleResult();
		return n != null && n.intValue() > 0;
	}

	/** Most specific location given decides the level; a store of the mapping's PSM first, then the lowest ID. */
	@SuppressWarnings("unchecked")
	Integer storeOfLocation(Integer stateId, Integer districtId, Integer blockId, Integer psm) {
		String where;
		Integer id;
		if (blockId != null) {
			where = "f.BlockID = :id";
			id = blockId;
		} else if (districtId != null) {
			where = "f.DistrictID = :id AND f.BlockID IS NULL";
			id = districtId;
		} else if (stateId != null) {
			where = "f.StateID = :id AND f.DistrictID IS NULL AND f.BlockID IS NULL";
			id = stateId;
		} else {
			where = "f.StateID IS NULL AND f.DistrictID IS NULL AND f.BlockID IS NULL";
			id = null;
		}
		jakarta.persistence.Query q = em.createNativeQuery("SELECT f.FacilityID FROM m_facility f WHERE " + where
				+ " AND (f.Deleted IS NULL OR f.Deleted = 0) "
				+ "ORDER BY CASE WHEN f.ProviderServiceMapID = :p THEN 0 ELSE 1 END, f.FacilityID")
				.setParameter("p", psm).setMaxResults(1);
		if (id != null) {
			q.setParameter("id", id);
		}
		List<Object> rows = q.getResultList();
		return rows.isEmpty() ? null : ((Number) rows.get(0)).intValue();
	}

	private static String locationText(M_UserServiceRoleMapping2 m) {
		if (m.getBlockID() != null) {
			return "block " + m.getBlockID();
		}
		if (m.getDistrictID() != null) {
			return "district " + m.getDistrictID();
		}
		if (m.getStateID() != null) {
			return "state " + m.getStateID();
		}
		return "National level";
	}
}
