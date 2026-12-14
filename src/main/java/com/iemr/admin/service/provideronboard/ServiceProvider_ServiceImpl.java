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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.iemr.admin.data.blocking.M_Providerservicemapping_Blocking;
import com.iemr.admin.data.provideronboard.M_ProviderServiceMapping;
import com.iemr.admin.data.provideronboard.M_UserservicerolemappingForRole;
import com.iemr.admin.data.provideronboard.ServiceProvider_Model;
import com.iemr.admin.data.provideronboard.V_Showprovideradmin;
import com.iemr.admin.exceptionhandler.DataNotFound;
import com.iemr.admin.repository.provideronboard.IemrServiceRepository1;
import com.iemr.admin.repository.provideronboard.M_ProviderServiceMappingRepo;
import com.iemr.admin.repository.provideronboard.M_UserservicerolemappingForRoleRepo;
import com.iemr.admin.repository.provideronboard.V_ShowprovideradminRepo;
import com.iemr.admin.data.locationmaster.M_District;
import com.iemr.admin.repo.locationmaster.MdistrictRepo;
import com.iemr.admin.repo.locationmaster.DistrictBlockRepo;
import com.iemr.admin.data.locationmaster.DistrictBlock;
import java.util.LinkedHashMap;
import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.repo.employeemaster.EmployeeMasterRepoo;
import com.iemr.admin.to.blocking.LocationDetailTO;
import com.iemr.admin.repo.indent.IndentLookupDao;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ServiceProvider_ServiceImpl implements ServiceProvider_Service {
	
	private Logger logger = LoggerFactory.getLogger(ServiceProvider_ServiceImpl.class);

	/**
	 * Author: Neeraj (298657); Date: 09-07-2017; Purpose: create Provider
	 */
	
	
	@Autowired
	private V_ShowprovideradminRepo v_ShowprovideradminRepo;
	
	@Autowired
	private M_UserservicerolemappingForRoleRepo m_UserservicerolemappingForRoleRepo;

	@Autowired
	private MdistrictRepo mdistrictRepo;

	@Autowired
	private EmployeeMasterRepoo employeeMasterRepoo;

	@Autowired
	private DistrictBlockRepo districtBlockRepo;

	/**
	 * Dropdown options for the logged-in provider admin, per serviceline:
	 * states -> districts -> blocks the admin may choose.
	 * A level not limited in the mapping (districtID / blockID null) is expanded to all
	 * districts of the state / all blocks of the district.
	 * Locks: State Admin = state, District Admin = state + district, Block Admin = all three.
	 */
	public Map<String, Object> getAdminLocationOptions(Integer userID, Integer serviceID) {
		Map<String, Object> scope = getAdminLocationScope(userID, serviceID);
		String permission = scope.get("adminPermissionType") == null ? ""
				: scope.get("adminPermissionType").toString().toLowerCase();
		boolean blockAdmin = permission.contains("block");
		boolean districtAdmin = permission.contains("district");
		boolean stateAdmin = !blockAdmin && !districtAdmin && permission.contains("state");

		@SuppressWarnings("unchecked")
		List<Map<String, Object>> locations = (List<Map<String, Object>>) scope.get("locations");

		// states / districts that are not limited -> need full master lists
		Set<Integer> expandStateIDs = new HashSet<>();
		Set<Integer> expandDistrictIDs = new HashSet<>();
		for (Map<String, Object> loc : locations) {
			if (loc.get("districtID") == null && loc.get("stateID") != null) {
				expandStateIDs.add((Integer) loc.get("stateID"));
			} else if (loc.get("districtID") != null && loc.get("blockID") == null) {
				expandDistrictIDs.add((Integer) loc.get("districtID"));
			}
		}
		Map<Integer, List<Map<String, Object>>> districtsByState = new HashMap<>();
		if (!expandStateIDs.isEmpty()) {
			for (M_District d : mdistrictRepo.getAllDistrictByStateIds(expandStateIDs)) {
				districtsByState.computeIfAbsent(d.getStateID(), k -> new ArrayList<>())
						.add(option("districtID", d.getDistrictID(), "districtName", d.getDistrictName()));
				expandDistrictIDs.add(d.getDistrictID());
			}
		}
		Map<Integer, List<Map<String, Object>>> blocksByDistrict = new HashMap<>();
		if (!expandDistrictIDs.isEmpty()) {
			for (DistrictBlock b : districtBlockRepo.findAllByDistrictIds(expandDistrictIDs)) {
				blocksByDistrict.computeIfAbsent(b.getDistrictID(), k -> new ArrayList<>())
						.add(option("blockID", b.getBlockID(), "blockName", b.getBlockName()));
			}
		}

		// serviceID -> stateID -> districtID -> blocks
		Map<Integer, Map<String, Object>> services = new LinkedHashMap<>();
		for (Map<String, Object> loc : locations) {
			Integer sID = (Integer) loc.get("serviceID");
			Map<String, Object> service = services.computeIfAbsent(sID, k -> {
				Map<String, Object> s = new LinkedHashMap<>();
				s.put("serviceID", loc.get("serviceID"));
				s.put("serviceName", loc.get("serviceName"));
				s.put("states", new LinkedHashMap<Integer, Map<String, Object>>());
				return s;
			});
			@SuppressWarnings("unchecked")
			Map<Integer, Map<String, Object>> states = (Map<Integer, Map<String, Object>>) service.get("states");
			Integer stID = (Integer) loc.get("stateID");
			Map<String, Object> state = states.computeIfAbsent(stID, k -> {
				Map<String, Object> s = new LinkedHashMap<>();
				s.put("stateID", loc.get("stateID"));
				s.put("stateName", loc.get("stateName"));
				s.put("providerServiceMapID", loc.get("providerServiceMapID"));
				s.put("districts", new LinkedHashMap<Integer, Map<String, Object>>());
				return s;
			});
			@SuppressWarnings("unchecked")
			Map<Integer, Map<String, Object>> districts = (Map<Integer, Map<String, Object>>) state.get("districts");
			Integer dID = (Integer) loc.get("districtID");
			if (dID == null) {
				// state not limited -> all districts of the state, all their blocks
				for (Map<String, Object> d : districtsByState.getOrDefault(stID, new ArrayList<>())) {
					Map<String, Object> district = new LinkedHashMap<>(d);
					district.put("blocks", new LinkedHashMap<Integer, Map<String, Object>>());
					putBlocks(district, blocksByDistrict.get(d.get("districtID")));
					districts.putIfAbsent((Integer) d.get("districtID"), district);
				}
				continue;
			}
			Map<String, Object> district = districts.computeIfAbsent(dID, k -> {
				Map<String, Object> m = option("districtID", loc.get("districtID"), "districtName", loc.get("districtName"));
				m.put("blocks", new LinkedHashMap<Integer, Map<String, Object>>());
				return m;
			});
			if (loc.get("blockID") == null) {
				putBlocks(district, blocksByDistrict.get(dID));
			} else {
				putBlocks(district, List.of(option("blockID", loc.get("blockID"), "blockName", loc.get("blockName"))));
			}
		}

		// maps keyed by id -> plain lists for the UI
		List<Map<String, Object>> serviceList = new ArrayList<>();
		for (Map<String, Object> service : services.values()) {
			@SuppressWarnings("unchecked")
			Map<Integer, Map<String, Object>> states = (Map<Integer, Map<String, Object>>) service.get("states");
			List<Map<String, Object>> stateList = new ArrayList<>();
			for (Map<String, Object> state : states.values()) {
				@SuppressWarnings("unchecked")
				Map<Integer, Map<String, Object>> districts = (Map<Integer, Map<String, Object>>) state.get("districts");
				List<Map<String, Object>> districtList = new ArrayList<>();
				for (Map<String, Object> district : districts.values()) {
					@SuppressWarnings("unchecked")
					Map<Integer, Map<String, Object>> blocks = (Map<Integer, Map<String, Object>>) district.get("blocks");
					district.put("blocks", new ArrayList<>(blocks.values()));
					districtList.add(district);
				}
				state.put("districts", districtList);
				stateList.add(state);
			}
			service.put("states", stateList);
			serviceList.add(service);
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put("userID", userID);
		result.put("adminPermissionType", scope.get("adminPermissionType"));
		result.put("stateLocked", stateAdmin || districtAdmin || blockAdmin);
		result.put("districtLocked", districtAdmin || blockAdmin);
		result.put("blockLocked", blockAdmin);
		result.put("servicelines", serviceList);
		return result;
	}

	private Map<String, Object> option(String idKey, Object id, String nameKey, Object name) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put(idKey, id);
		m.put(nameKey, name);
		return m;
	}

	private void putBlocks(Map<String, Object> district, List<Map<String, Object>> blocks) {
		if (blocks == null) {
			return;
		}
		@SuppressWarnings("unchecked")
		Map<Integer, Map<String, Object>> target = (Map<Integer, Map<String, Object>>) district.get("blocks");
		for (Map<String, Object> b : blocks) {
			target.putIfAbsent((Integer) b.get("blockID"), b);
		}
	}

	/**
	 * All locations assigned to a provider admin in Provider Admin - Provider Mapping.
	 * serviceID null = every serviceline of the admin.
	 */
	public Map<String, Object> getAdminLocationScope(Integer userID, Integer serviceID) {
		Map<String, Object> result = new HashMap<>();
		M_User1 user = employeeMasterRepoo.findByUserID(userID);
		result.put("userID", userID);
		result.put("adminPermissionType", user != null ? user.getAdminPermissionType() : null);
		List<Map<String, Object>> locations = new ArrayList<>();
		for (Object[] row : m_UserservicerolemappingForRoleRepo.getAdminLocationScope(userID, serviceID)) {
			Map<String, Object> location = new HashMap<>();
			location.put("uSRMappingID", toInteger(row[0]));
			location.put("providerServiceMapID", toInteger(row[1]));
			location.put("serviceID", toInteger(row[2]));
			location.put("serviceName", row[3]);
			location.put("stateID", toInteger(row[4]));
			location.put("stateName", row[5]);
			location.put("districtID", toInteger(row[6]));
			location.put("districtName", row[7]);
			location.put("blockID", toInteger(row[8]));
			location.put("blockName", row[9]);
			locations.add(location);
		}
		result.put("locations", locations);
		return result;
	}

	private Integer toInteger(Object value) {
		return value == null ? null : ((Number) value).intValue();
	}

	/**
	 * Validates one provider admin mapping row against the admin's adminPermissionType:
	 * National Admin / no type -> states only (no rule here)
	 * State Admin    -> one state, one or more districts
	 * District Admin -> one state, one district, one or more blocks
	 * Block Admin    -> one state, one district, exactly one block
	 * @return error message, or null when the row is valid
	 */
	public String validateLocationMapping(Integer userID, List<LocationDetailTO> locations) {
		if (userID == null) {
			return null;
		}
		M_User1 user = employeeMasterRepoo.findByUserID(userID);
		String permission = (user == null || user.getAdminPermissionType() == null) ? ""
				: user.getAdminPermissionType().toLowerCase();
		boolean blockAdmin = permission.contains("block");
		boolean districtAdmin = permission.contains("district");
		boolean stateAdmin = !blockAdmin && !districtAdmin && permission.contains("state");
		if (!blockAdmin && !districtAdmin && !stateAdmin) {
			return null;
		}
		if (locations == null || locations.isEmpty()) {
			return "Location details are required for " + user.getAdminPermissionType();
		}
		Set<Integer> stateIDs = new HashSet<>();
		Set<Integer> districtIDs = new HashSet<>();
		for (LocationDetailTO location : locations) {
			if (location == null || location.getDistrictID() == null) {
				return "District is required for " + user.getAdminPermissionType();
			}
			if ((blockAdmin || districtAdmin) && location.getBlockID() == null) {
				return "Block is required for " + user.getAdminPermissionType();
			}
			stateIDs.add(location.getStateID());
			districtIDs.add(location.getDistrictID());
		}
		if (stateIDs.size() > 1) {
			return user.getAdminPermissionType() + " can be mapped to only one state";
		}
		if ((blockAdmin || districtAdmin) && districtIDs.size() > 1) {
			return user.getAdminPermissionType() + " can be mapped to only one district";
		}
		if (blockAdmin && locations.size() > 1) {
			return user.getAdminPermissionType() + " can be mapped to only one block";
		}
		return null;
	}

	@Autowired
	private IemrServiceRepository1 iemrServiceRepository1;

	public void setIemrServiceRepository1(IemrServiceRepository1 iemrServiceRepository1) {
		this.iemrServiceRepository1 = iemrServiceRepository1;
	}

	@Override
	public Integer createProvider(Set<ServiceProvider_Model> serviceProvider_Model) {
		ArrayList<ServiceProvider_Model> objList = null;
		logger.info("Inside creating provider.....");
		objList = (ArrayList<ServiceProvider_Model>) this.iemrServiceRepository1.saveAll(serviceProvider_Model);
		Integer serviceProviderId = objList.get(0).getServiceProviderId();
		logger.info("provider created");
		
		
		return serviceProviderId;
	}

	private M_ProviderServiceMappingRepo m_ProviderServiceMappingRepo;

	@Autowired
	public void setM_ProviderServiceMappingRepo(M_ProviderServiceMappingRepo m_ProviderServiceMappingRepo) {
		this.m_ProviderServiceMappingRepo = m_ProviderServiceMappingRepo;
	}

	@Override
	public List<M_ProviderServiceMapping> mapProviderStateService(
			Set<M_ProviderServiceMapping> m_ProviderServiceMappingSet) {
		List<M_ProviderServiceMapping> sevProMapList = new ArrayList<M_ProviderServiceMapping>();
		sevProMapList = (List<M_ProviderServiceMapping>) this.m_ProviderServiceMappingRepo
				.saveAll(m_ProviderServiceMappingSet);
		
		return sevProMapList;
	}

	public String getProviderName(String serviceProviderName) {
		return iemrServiceRepository1.getProviderName(serviceProviderName);
	}

	public M_ProviderServiceMapping getProviderserviceMapId(Integer providerServiceMapID) {
		M_ProviderServiceMapping data=m_ProviderServiceMappingRepo.getPSMID(providerServiceMapID);
		return data;
	}

	public ArrayList<ServiceProvider_Model> getAllProviderName() {
		
		return iemrServiceRepository1.getAllProviderName();
	}

	public ServiceProvider_Model getProviderData(Integer serviceProviderId) {
		// TODO Auto-generated method stub
		return iemrServiceRepository1.getProviderData(serviceProviderId);
	}

	public ServiceProvider_Model upDateProviderDetails(ServiceProvider_Model getProviderDetails) {
		ServiceProvider_Model data=	iemrServiceRepository1.save(getProviderDetails);
		return data;
	}

	public ArrayList<ServiceProvider_Model> createProvider(List<ServiceProvider_Model> createServiceProvider) {
		
		return (ArrayList<ServiceProvider_Model>) iemrServiceRepository1.saveAll(createServiceProvider);
	}

	public ArrayList<ServiceProvider_Model> createProvider1(List<ServiceProvider_Model> createServiceProvider) {
		if(createServiceProvider.isEmpty())
		throw new DataNotFound("Please Enter valid data"); 
		else{
		ArrayList<ServiceProvider_Model> data=(ArrayList<ServiceProvider_Model>)iemrServiceRepository1.saveAll(createServiceProvider);
		if(data.isEmpty()){
		 throw new DataNotFound("Please Enter valid data");
		}else 
			return data;
	}

	}

	@PersistenceContext
	private EntityManager em;

	@Autowired
	private IndentLookupDao indentLookupDao;

	@Transactional
	public ArrayList<M_UserservicerolemappingForRole> AddUserRole(List<M_UserservicerolemappingForRole> resList) {
		
		
		ArrayList<M_UserservicerolemappingForRole> data= (ArrayList<M_UserservicerolemappingForRole>) m_UserservicerolemappingForRoleRepo.saveAll(resList);
		clearAdminStore(data);
		return data;
	}

	/**
	 * An admin's store comes from the mapped location (block / district / state store), so a
	 * Provider Admin row (role 11) keeps no FacilityID: a store written there by hand pinned the
	 * admin to a store of another location and hid the transfers sent to the real one.
	 */
	private void clearAdminStore(List<M_UserservicerolemappingForRole> rows) {
		List<Integer> ids = new ArrayList<>();
		for (M_UserservicerolemappingForRole r : rows) {
			if (r != null && r.getuSRMappingID() != null) {
				ids.add(r.getuSRMappingID());
			}
		}
		if (!ids.isEmpty()) {
			em.createNativeQuery("UPDATE m_userservicerolemapping SET FacilityID = NULL "
					+ "WHERE USRMappingID IN (:ids) AND RoleID = 11 AND FacilityID IS NOT NULL")
					.setParameter("ids", ids).executeUpdate();
		}
	}

	/** Read-only store of each listed admin mapping (storeID / storeName). */
	@SuppressWarnings("unchecked")
	private void setStoreDetails(List<V_Showprovideradmin> data) {
		Set<Integer> ids = new HashSet<>();
		Set<Integer> users = new HashSet<>();
		for (V_Showprovideradmin row : data) {
			if (row.getuSRMappingID() != null) {
				ids.add(row.getuSRMappingID());
				if (row.getUserID() != null) {
					users.add(row.getUserID());
				}
			}
		}
		if (ids.isEmpty()) {
			return;
		}
		Map<Integer, Integer> storeOf = new HashMap<>();
		// a store set on the mapping itself (older rows) is what the system uses
		for (Object[] r : (List<Object[]>) em.createNativeQuery("SELECT USRMappingID, FacilityID FROM "
				+ "m_userservicerolemapping WHERE USRMappingID IN (:ids) AND FacilityID IS NOT NULL")
				.setParameter("ids", ids).getResultList()) {
			storeOf.put(((Number) r[0]).intValue(), ((Number) r[1]).intValue());
		}
		// otherwise the store of the mapped location, first one in the order the indent / stock APIs use
		for (Integer userId : users) {
			for (Object[] r : indentLookupDao.findAdminStoreMappings(userId)) {
				Integer usr = IndentLookupDao.toInt(r[0]);
				if (ids.contains(usr)) {
					storeOf.putIfAbsent(usr, IndentLookupDao.toInt(r[1]));
				}
			}
		}
		if (storeOf.isEmpty()) {
			return;
		}
		Map<Integer, String> names = new HashMap<>();
		for (Object[] r : (List<Object[]>) em.createNativeQuery("SELECT FacilityID, FacilityName FROM m_facility "
				+ "WHERE FacilityID IN (:f)").setParameter("f", new HashSet<>(storeOf.values())).getResultList()) {
			names.put(((Number) r[0]).intValue(), (String) r[1]);
		}
		for (V_Showprovideradmin row : data) {
			Integer store = storeOf.get(row.getuSRMappingID());
			if (store != null) {
				row.setStoreID(store);
				row.setStoreName(names.get(store));
			}
		}
	}

	public M_UserservicerolemappingForRole getPADataForEdit(Integer uSRMappingID) {
		M_UserservicerolemappingForRole getData=m_UserservicerolemappingForRoleRepo.findByUSRMappingID(uSRMappingID);
		return getData;
	}

	@Transactional
	public M_UserservicerolemappingForRole insertEditedData(M_UserservicerolemappingForRole getdataforedit) {
	
		
		M_UserservicerolemappingForRole data=m_UserservicerolemappingForRoleRepo.save(getdataforedit);
		clearAdminStore(java.util.List.of(data));
		return data;
	}

	public ArrayList<V_Showprovideradmin> getProviderAdmins() {
		ArrayList<V_Showprovideradmin> data=v_ShowprovideradminRepo.getAllProviderAdmin();
		try {
			setDistrictAndBlockDetails(data);
		} catch (Exception e) {
			// list must still load even if location enrichment fails
			logger.error("Error while setting district/block for provider admin mapping: " + e.getMessage(), e);
		}
		try {
			setStoreDetails(data);
		} catch (Exception e) {
			logger.error("Error while setting the store of provider admin mappings: " + e.getMessage(), e);
		}
		return data;
	}

	/* District / Block level provider admin mapping: v_showprovideradmin does not carry
	   DistrictID / Blockid, so they are read from m_userservicerolemapping by USRMappingID */
	private void setDistrictAndBlockDetails(List<V_Showprovideradmin> data) {
		if (data == null || data.isEmpty()) {
			return;
		}
		Set<Integer> usrMappingIDs = new HashSet<>();
		for (V_Showprovideradmin row : data) {
			if (row.getuSRMappingID() != null) {
				usrMappingIDs.add(row.getuSRMappingID());
			}
		}
		Map<Integer, M_UserservicerolemappingForRole> mappingById = new HashMap<>();
		Set<Integer> districtIDs = new HashSet<>();
		for (M_UserservicerolemappingForRole mapping : m_UserservicerolemappingForRoleRepo.findAllById(usrMappingIDs)) {
			if (mapping.getDistrictID() != null || mapping.getBlockID() != null) {
				mappingById.put(mapping.getuSRMappingID(), mapping);
				if (mapping.getDistrictID() != null) {
					districtIDs.add(mapping.getDistrictID());
				}
			}
		}
		if (mappingById.isEmpty()) {
			return;
		}
		Map<Integer, String> districtNames = new HashMap<>();
		for (M_District district : mdistrictRepo.findAllById(districtIDs)) {
			districtNames.put(district.getDistrictID(), district.getDistrictName());
		}
		for (V_Showprovideradmin row : data) {
			M_UserservicerolemappingForRole mapping = mappingById.get(row.getuSRMappingID());
			if (mapping != null) {
				row.setDistrictID(mapping.getDistrictID());
				row.setDistrictName(districtNames.get(mapping.getDistrictID()));
				row.setBlockID(mapping.getBlockID());
				row.setBlockName(mapping.getBlockName());
			}
		}
	}
}
