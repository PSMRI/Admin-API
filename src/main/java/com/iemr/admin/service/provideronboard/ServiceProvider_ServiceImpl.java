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
import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.repo.employeemaster.EmployeeMasterRepoo;
import com.iemr.admin.to.blocking.LocationDetailTO;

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

	public ArrayList<M_UserservicerolemappingForRole> AddUserRole(List<M_UserservicerolemappingForRole> resList) {
		
		
		ArrayList<M_UserservicerolemappingForRole> data= (ArrayList<M_UserservicerolemappingForRole>) m_UserservicerolemappingForRoleRepo.saveAll(resList);
		return data;
	}

	public M_UserservicerolemappingForRole getPADataForEdit(Integer uSRMappingID) {
		M_UserservicerolemappingForRole getData=m_UserservicerolemappingForRoleRepo.findByUSRMappingID(uSRMappingID);
		return getData;
	}

	public M_UserservicerolemappingForRole insertEditedData(M_UserservicerolemappingForRole getdataforedit) {
	
		
		M_UserservicerolemappingForRole data=m_UserservicerolemappingForRoleRepo.save(getdataforedit);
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
