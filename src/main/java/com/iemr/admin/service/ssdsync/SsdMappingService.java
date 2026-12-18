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
package com.iemr.admin.service.ssdsync;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.iemr.admin.data.employeemaster.AshaSupervisorMapping;
import com.iemr.admin.data.employeemaster.M_Role;
import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.data.employeemaster.M_UserServiceRoleMapping2;
import com.iemr.admin.data.facilitytype.M_facilitytype;
import com.iemr.admin.data.locationmaster.DistrictBlock;
import com.iemr.admin.data.locationmaster.M_District;
import com.iemr.admin.data.rolemaster.StateMasterForRole;
import com.iemr.admin.data.store.FacilityVillageMapping;
import com.iemr.admin.data.store.M_Facility;
import com.iemr.admin.model.ssdsync.SsdAnm;
import com.iemr.admin.model.ssdsync.SsdAsha;
import com.iemr.admin.model.ssdsync.SsdAshaPage;
import com.iemr.admin.model.ssdsync.SsdMapRequest;
import com.iemr.admin.model.ssdsync.SsdMapRow;
import com.iemr.admin.repo.employeemaster.RoleRepo;
import com.iemr.admin.repo.ssdsync.SsdMappingRepo;
import com.iemr.admin.repo.ssdsync.SsdUserLookupRepo;
import com.iemr.admin.repository.facilitytype.M_facilitytypeRepo;
import com.iemr.admin.service.employeemaster.AshaSupervisorMappingService;
import com.iemr.admin.service.employeemaster.EmployeeMasterInter;
import com.iemr.admin.service.locationmaster.LocationMasterServiceInter;
import com.iemr.admin.service.rolemaster.Role_MasterInter;

/**
 * Auto work-location mapping from SSD, the same rows the manual Work Location Mapping
 * screen saves (m_UserServiceRoleMapping through EmployeeMasterInter.mapRole, and
 * asha_supervisor_mapping through AshaSupervisorMappingService):
 * <ul>
 * <li>ASHA → ASHA role, facility = her SSD sub-centre, villages = her SSD village(s)
 * found among the sub-centre's villages (all of them when none matches);</li>
 * <li>ANM / CHO → the chosen role (ASHA Supervisor), facility = her SSD sub-centre,
 * villages = all villages of the sub-centre, and every ASHA mapped to that
 * sub-centre is put under her (asha_supervisor_mapping).</li>
 * </ul>
 * Users are found by Employee ID (MCTS id / emp_id), else by username = SSD phone.
 */
@Service
public class SsdMappingService {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	private static final int SSD_PAGE = 500;

	@Value("${ssd.asha.state-name:Assam}")
	private String stateName;

	private final SsdAshaClient ashaClient;
	private final SsdAnmClient anmClient;
	private final SsdUserLookupRepo userLookup;
	private final SsdMappingRepo mappingRepo;
	private final RoleRepo roleRepo;
	private final M_facilitytypeRepo facilityTypeRepo;
	private final EmployeeMasterInter employeeMaster;
	private final AshaSupervisorMappingService supervisorService;
	private final Role_MasterInter roleMaster;
	private final LocationMasterServiceInter locationMaster;
	private final TransactionTemplate tx;

	public SsdMappingService(SsdAshaClient ashaClient, SsdAnmClient anmClient, SsdUserLookupRepo userLookup,
			SsdMappingRepo mappingRepo, RoleRepo roleRepo, M_facilitytypeRepo facilityTypeRepo,
			EmployeeMasterInter employeeMaster, AshaSupervisorMappingService supervisorService,
			Role_MasterInter roleMaster, LocationMasterServiceInter locationMaster,
			PlatformTransactionManager transactionManager) {
		this.ashaClient = ashaClient;
		this.anmClient = anmClient;
		this.userLookup = userLookup;
		this.mappingRepo = mappingRepo;
		this.roleRepo = roleRepo;
		this.facilityTypeRepo = facilityTypeRepo;
		this.employeeMaster = employeeMaster;
		this.supervisorService = supervisorService;
		this.roleMaster = roleMaster;
		this.locationMaster = locationMaster;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/** One SSD person, from either list. */
	private static final class Unit {
		String kind;
		String ssdId;
		String name;
		String mobile;
		String block;
		String facility;
		Set<String> villages = new LinkedHashSet<>();
		boolean inactive;
		String status;
	}

	/** Everything a preview needs, loaded once. */
	private static final class Context {
		SsdMapRequest req;
		String ssdDistrictName;
		Integer stateId;
		Integer districtId;
		String districtName;
		List<M_Facility> facilities = new ArrayList<>();
		Map<Integer, String> blockNames = new HashMap<>();
		Map<Integer, List<FacilityVillageMapping>> villages = new HashMap<>();
		Map<Integer, M_facilitytype> types = new HashMap<>();
		Integer maxLevel;
		Map<Integer, M_Role> roles = new HashMap<>();
	}

	/* ================================================================== */
	/* Preview */
	/* ================================================================== */

	public String preview(SsdMapRequest req) {
		Context c = new Context();
		List<SsdMapRow> rows = build(req, c);
		return output(c, rows, null).toString();
	}

	/* ================================================================== */
	/* Apply */
	/* ================================================================== */

	public String apply(SsdMapRequest req, String actor, String authToken) {
		Context c = new Context();
		List<SsdMapRow> rows = build(req, c);
		Set<String> only = new HashSet<>();
		if (req.getSsdIds() != null) {
			req.getSsdIds().stream().filter(x -> x != null && !x.isBlank()).forEach(x -> only.add(x.trim()));
		}
		String by = actor == null || actor.isBlank() ? "SSD-Sync" : actor;
		List<SsdMapRow> processed = new ArrayList<>();
		for (SsdMapRow r : rows) {
			if (!only.isEmpty() && !only.contains(r.getSsdId())) {
				continue;
			}
			processed.add(r);
			if (!r.isMappable()) {
				r.setResult("SKIPPED");
				continue;
			}
			try {
				tx.executeWithoutResult(s -> applyRow(r, c, by, authToken));
				r.setResult("MAPPED");
				r.setStatus(SsdMapRow.MAPPED);
				r.setMappable(false);
			} catch (Exception e) {
				logger.error("SSD mapping failed for " + r.getKind() + " " + r.getSsdId(), e);
				r.setResult("FAILED");
				r.setMessage("Could not map: " + rootMessage(e));
			}
		}
		Map<String, Integer> counts = new LinkedHashMap<>();
		counts.put("MAPPED", 0);
		counts.put("SKIPPED", 0);
		counts.put("FAILED", 0);
		processed.forEach(r -> counts.merge(r.getResult(), 1, Integer::sum));
		return output(c, processed, counts).toString();
	}

	private void applyRow(SsdMapRow r, Context c, String by, String authToken) {
		if (SsdMapRow.READY.equals(r.getStatus())) {
			M_User1 user = userLookup.findById(r.getUserID())
					.orElseThrow(() -> new SsdSyncException("User " + r.getUserID() + " no longer exists"));
			M_UserServiceRoleMapping2 m = new M_UserServiceRoleMapping2();
			m.setUserID(r.getUserID());
			m.setRoleID(r.getRoleID());
			m.setProviderServiceMapID(c.req.getProviderServiceMapID());
			m.setWorkingLocationID(c.req.getWorkingLocationID());
			m.setStateID(c.stateId);
			m.setDistrictID(c.districtId);
			m.setBlockID(r.getBlockID());
			m.setBlockName(r.getBlockName());
			if (!r.getVillageIDs().isEmpty()) {
				m.setVillageID(r.getVillageIDs().stream().map(String::valueOf).toArray(String[]::new));
				m.setVillageName(r.getVillageNames().toArray(new String[0]));
			}
			m.setFacilityID(r.getFacilityID());
			m.setCreatedBy(by);
			m.setServiceProviderID(user.getServiceProviderID());
			m.setDeleted(false);
			try {
				employeeMaster.mapRole(new ArrayList<>(List.of(m)), authToken);
			} catch (RuntimeException e) {
				throw e;
			} catch (Exception e) {
				throw new IllegalStateException(e.getMessage(), e);
			}
		}
		if (!r.getAshaToMap().isEmpty()) {
			List<AshaSupervisorMapping> list = new ArrayList<>();
			for (Integer ashaUserID : r.getAshaToMap()) {
				AshaSupervisorMapping a = new AshaSupervisorMapping();
				a.setSupervisorUserID(r.getUserID());
				a.setAshaUserID(ashaUserID);
				a.setFacilityID(r.getFacilityID());
				a.setCreatedBy(by);
				list.add(a);
			}
			supervisorService.saveAshaSupervisorMappings(list);
		}
		r.setMessage(SsdMapRow.ADD_ASHAS.equals(r.getStatus())
				? r.getAshaToMap().size() + " ASHA(s) put under " + r.getUserName()
				: "Mapped to " + r.getFacilityName() + " with " + r.getVillageIDs().size() + " village(s)"
						+ (r.getAshaToMap().isEmpty() ? "" : " and " + r.getAshaToMap().size() + " ASHA(s)"));
	}

	/* ================================================================== */
	/* Build rows */
	/* ================================================================== */

	private List<SsdMapRow> build(SsdMapRequest req, Context c) {
		if (req == null) {
			throw new SsdSyncException("Request body is required");
		}
		if (req.getProviderServiceMapID() == null) {
			throw new SsdSyncException("Select the service line (providerServiceMapID)");
		}
		c.req = req;
		boolean asha = !"ANM".equalsIgnoreCase(req.getSource());
		List<Unit> units = asha ? ashaUnits(req, c) : anmUnits(req, c);
		resolveDistrict(c);
		loadMasters(c, req);

		// users by Employee ID, else by username = phone
		Set<String> ids = units.stream().map(u -> u.ssdId).filter(x -> x != null).collect(Collectors.toSet());
		Set<String> phones = units.stream().map(u -> u.mobile).filter(x -> x != null).collect(Collectors.toSet());
		Map<String, M_User1> byEmp = new HashMap<>();
		Map<String, M_User1> byPhone = new HashMap<>();
		for (List<String> part : chunks(ids)) {
			userLookup.findActiveByEmployeeIds(part).forEach(u -> byEmp.putIfAbsent(u.getEmployeeID().trim(), u));
		}
		for (List<String> part : chunks(phones)) {
			userLookup.findActiveByUserNames(part).forEach(u -> byPhone.put(u.getUserName(), u));
		}
		Map<String, M_User1> userOf = new HashMap<>();
		for (Unit u : units) {
			M_User1 user = u.ssdId == null ? null : byEmp.get(u.ssdId);
			if (user == null && u.mobile != null) {
				user = byPhone.get(u.mobile);
			}
			if (user != null) {
				userOf.put(u.kind + "|" + u.ssdId, user);
			}
		}
		Set<Integer> userIds = userOf.values().stream().map(M_User1::getUserID).collect(Collectors.toSet());
		Map<Integer, List<M_UserServiceRoleMapping2>> usr = new HashMap<>();
		for (List<Integer> part : chunks(userIds)) {
			mappingRepo.findActiveRoleMappings(part, req.getProviderServiceMapID())
					.forEach(m -> usr.computeIfAbsent(m.getUserID(), k -> new ArrayList<>()).add(m));
		}

		// supervisors: ASHAs mapped to their sub-centres, and existing supervisor rows
		Map<Integer, Set<Integer>> ashasOf = new HashMap<>();
		Map<Integer, Set<String>> supOf = new HashMap<>();
		if (!asha && req.getAshaRoleID() != null && !c.facilities.isEmpty()) {
			Set<Integer> fids = c.facilities.stream().map(M_Facility::getFacilityID).collect(Collectors.toSet());
			for (List<Integer> part : chunks(fids)) {
				mappingRepo.findActiveRoleMappingsByFacilities(part, req.getAshaRoleID(), req.getProviderServiceMapID())
						.forEach(m -> ashasOf.computeIfAbsent(m.getFacilityID(), k -> new LinkedHashSet<>())
								.add(m.getUserID()));
				mappingRepo.findActiveSupervisorMappings(part)
						.forEach(a -> supOf.computeIfAbsent(a.getFacilityID(), k -> new HashSet<>())
								.add(a.getSupervisorUserID() + "|" + a.getAshaUserID()));
			}
		}

		List<SsdMapRow> rows = new ArrayList<>();
		for (Unit u : units) {
			SsdMapRow r = new SsdMapRow();
			r.setKind(u.kind);
			r.setSsdId(u.ssdId);
			r.setName(u.name);
			r.setMobile(u.mobile);
			r.setSsdBlock(u.block);
			r.setSsdFacility(u.facility);
			r.setSsdVillages(new ArrayList<>(u.villages));
			Integer roleID = "ASHA".equals(u.kind) ? req.getAshaRoleID()
					: "ANM".equals(u.kind) ? req.getAnmRoleID() : req.getChoRoleID();
			M_Role role = roleID == null ? null : c.roles.get(roleID);
			r.setRoleID(roleID);
			r.setRoleName(role == null ? null : role.getRoleName());
			M_User1 user = userOf.get(u.kind + "|" + u.ssdId);
			if (user != null) {
				r.setUserID(user.getUserID());
				r.setUserName(user.getUserName());
				r.setEmployeeID(trim(user.getEmployeeID()));
				// found by phone: no user has the SSD id as Employee ID, so it can be set on this one
				r.setEmployeeIdUpdatable(u.ssdId != null && !u.ssdId.equals(r.getEmployeeID()));
			}
			r.setSsdStatus(u.status);

			// facility in the district
			M_Facility f = null;
			String facIssue = null;
			if (u.facility == null || u.facility.isEmpty()) {
				facIssue = "Sub-centre is blank in SSD";
			} else {
				List<M_Facility> found = findFacility(c, u.block, u.facility);
				if (found.size() == 1) {
					f = found.get(0);
				} else if (found.isEmpty()) {
					facIssue = "Sub-centre '" + u.facility + "' is not in the facility master; create it in SSD Facility Sync";
				} else {
					facIssue = "More than one facility named '" + u.facility + "' in " + c.districtName;
				}
			}
			if (f != null) {
				r.setFacilityID(f.getFacilityID());
				r.setFacilityName(f.getFacilityName());
				r.setBlockID(f.getBlockID());
				r.setBlockName(c.blockNames.get(f.getBlockID()));
			}

			// status, in order of what blocks the mapping
			List<M_UserServiceRoleMapping2> mine = user == null ? List.of()
					: usr.getOrDefault(user.getUserID(), List.of()).stream()
							.filter(m -> roleID != null && roleID.equals(m.getRoleID())).collect(Collectors.toList());
			boolean supervisor = role != null && "asha supervisor".equalsIgnoreCase(clean(role.getRoleName()));
			M_UserServiceRoleMapping2 here = f == null ? null
					: mine.stream().filter(m -> m.getFacilityID() != null && m.getFacilityID().equals(r.getFacilityID()))
							.findFirst().orElse(null);
			if (user == null && u.inactive) {
				set(r, SsdMapRow.INACTIVE, false, "Inactive in SSD (" + u.status + "); not registered, not mapped");
			} else if (user == null) {
				set(r, SsdMapRow.NO_USER, false, "ASHA".equals(u.kind)
						? "User not found (Employee ID " + u.ssdId + "); create it in Sync ASHA first"
						: "User not found (Employee ID " + u.ssdId + "); create it in Sync ANM / CHO first");
			} else if (role == null) {
				set(r, SsdMapRow.NO_ROLE, false, "Select the role for " + u.kind);
			} else if (u.inactive && here == null) {
				set(r, SsdMapRow.INACTIVE, false, "Inactive in SSD (" + u.status + "); not mapped");
			} else if (here != null) {
				if (supervisor) {
					addAshas(r, ashasOf, supOf);
				}
				if (!r.getAshaToMap().isEmpty()) {
					set(r, SsdMapRow.ADD_ASHAS, true, "Mapped to " + r.getFacilityName() + "; "
							+ r.getAshaToMap().size() + " ASHA(s) of it are not under " + user.getUserName() + " yet");
				} else {
					set(r, SsdMapRow.MAPPED, false, "Already mapped to " + r.getFacilityName() + " as " + r.getRoleName()
							+ (supervisor ? " (" + r.getAshaTotal() + " ASHAs)" : ""));
				}
			} else if (!mine.isEmpty() && !supervisor) {
				M_UserServiceRoleMapping2 other = mine.get(0);
				r.setCurrentMapping(facilityLabel(c, other.getFacilityID()));
				set(r, SsdMapRow.MAPPED_ELSEWHERE, false, "Already mapped as " + r.getRoleName() + " to "
						+ r.getCurrentMapping() + "; change it in Work Location Mapping");
			} else if (f == null) {
				set(r, facIssue != null && facIssue.startsWith("More") ? SsdMapRow.AMBIGUOUS_FACILITY
						: SsdMapRow.NO_FACILITY, false, facIssue);
			} else if ("ASHA".equals(u.kind) && !isSubCentre(c, f)) {
				set(r, SsdMapRow.NOT_SUB_CENTRE, false,
						f.getFacilityName() + " is not a sub-centre level facility; ASHA needs a sub-centre");
			} else {
				List<FacilityVillageMapping> vills = c.villages.getOrDefault(f.getFacilityID(), List.of());
				if (vills.isEmpty()) {
					set(r, SsdMapRow.NO_VILLAGES, false, f.getFacilityName()
							+ " has no villages; map them in SSD Facility Sync first");
				} else {
					pickVillages(r, u, vills);
					if (supervisor) {
						addAshas(r, ashasOf, supOf);
					}
					if (!mine.isEmpty()) {
						r.setCurrentMapping(mine.stream().map(m -> facilityLabel(c, m.getFacilityID()))
								.collect(Collectors.joining(", ")));
					}
					set(r, SsdMapRow.READY, true, "Will map to " + f.getFacilityName() + " with "
							+ r.getVillageIDs().size() + " village(s)"
							+ (supervisor ? " and " + r.getAshaToMap().size() + " ASHA(s)" : "")
							+ (r.getCurrentMapping() != null ? " (also mapped to " + r.getCurrentMapping() + ")" : ""));
				}
			}
			rows.add(r);
		}
		return rows;
	}

	private static void addAshas(SsdMapRow r, Map<Integer, Set<Integer>> ashasOf, Map<Integer, Set<String>> supOf) {
		Set<Integer> ashas = ashasOf.getOrDefault(r.getFacilityID(), Set.of());
		Set<String> done = supOf.getOrDefault(r.getFacilityID(), Set.of());
		r.setAshaTotal(ashas.size());
		r.setAshaToMap(ashas.stream().filter(a -> !a.equals(r.getUserID()) && !done.contains(r.getUserID() + "|" + a))
				.collect(Collectors.toList()));
	}

	/** ASHA: her SSD villages among the sub-centre's villages, else all; supervisors: all. */
	private static void pickVillages(SsdMapRow r, Unit u, List<FacilityVillageMapping> vills) {
		List<FacilityVillageMapping> chosen = new ArrayList<>();
		if ("ASHA".equals(u.kind) && !u.villages.isEmpty()) {
			Set<String> keys = u.villages.stream().map(SsdMappingService::villageKey).collect(Collectors.toSet());
			for (FacilityVillageMapping v : vills) {
				if (keys.contains(villageKey(v.getVillageName()))) {
					chosen.add(v);
				}
			}
			if (chosen.isEmpty()) {
				r.setVillageNote("SSD village " + String.join(", ", u.villages) + " is not among the "
						+ vills.size() + " villages of the sub-centre; all are used");
			}
		}
		if (chosen.isEmpty()) {
			chosen = vills;
		}
		for (FacilityVillageMapping v : chosen) {
			if (!r.getVillageIDs().contains(v.getDistrictBranchID())) {
				r.getVillageIDs().add(v.getDistrictBranchID());
				r.getVillageNames().add(v.getVillageName() == null ? String.valueOf(v.getDistrictBranchID())
						: v.getVillageName());
			}
		}
	}

	private boolean isSubCentre(Context c, M_Facility f) {
		if (c.maxLevel == null || f.getFacilityTypeID() == null) {
			return true;
		}
		M_facilitytype t = c.types.computeIfAbsent(f.getFacilityTypeID(), facilityTypeRepo::findByFacilityTypeID);
		return t == null || t.getLevelValue() == null || t.getLevelValue().equals(c.maxLevel);
	}

	private static String facilityLabel(Context c, Integer facilityID) {
		if (facilityID == null) {
			return "no facility";
		}
		return c.facilities.stream().filter(f -> facilityID.equals(f.getFacilityID())).map(M_Facility::getFacilityName)
				.findFirst().orElse("facility " + facilityID);
	}

	/** Facility of the district by name; when several, the one in the SSD block. */
	private List<M_Facility> findFacility(Context c, String ssdBlock, String name) {
		String n = norm(name);
		List<M_Facility> found = c.facilities.stream().filter(f -> norm(f.getFacilityName()).equals(n))
				.collect(Collectors.toList());
		if (found.isEmpty()) {
			String core = core(name);
			if (!core.isEmpty()) {
				found = c.facilities.stream().filter(f -> core(f.getFacilityName()).equals(core))
						.collect(Collectors.toList());
			}
		}
		if (found.size() > 1 && ssdBlock != null) {
			String bk = blockKey(ssdBlock);
			List<M_Facility> inBlock = found.stream()
					.filter(f -> bk.equals(blockKey(c.blockNames.get(f.getBlockID())))).collect(Collectors.toList());
			if (!inBlock.isEmpty()) {
				found = inBlock;
			}
		}
		return found;
	}

	/* ================================================================== */
	/* SSD data */
	/* ================================================================== */

	private List<Unit> ashaUnits(SsdMapRequest req, Context c) {
		if (req.getDistId() == null || req.getDistId() < 1) {
			throw new SsdSyncException("SSD district id (distId) is required");
		}
		Map<String, Unit> byId = new LinkedHashMap<>();
		int page = 1;
		while (true) {
			SsdAshaPage p = ashaClient.fetchPage(req.getDistId(), page, SSD_PAGE);
			if (c.ssdDistrictName == null) {
				c.ssdDistrictName = clean(p.getDistrictName());
			}
			if (p.getData() != null) {
				for (SsdAsha a : p.getData()) {
					String id = trim(a.getAshaMctsEmpId());
					if (id == null) {
						continue;
					}
					Unit u = byId.computeIfAbsent(id, k -> new Unit());
					u.kind = "ASHA";
					u.ssdId = id;
					u.name = clean(a.getAshaName());
					u.mobile = SsdAshaSyncService.normalizePhone(a.getContactNo());
					u.block = clean(a.getBphcName());
					String sub = clean(a.getHealthSubfacility());
					u.facility = sub == null || sub.isEmpty() ? clean(a.getHealthFacility()) : sub;
					if (!SsdAshaSyncService.isActive(a)) {
						u.inactive = true;
						String cs = clean(a.getAshaCurrentStatus());
						u.status = "asha_status " + a.getAshaStatus() + (cs == null || cs.isEmpty() ? "" : ", " + cs);
					}
					String v = clean(a.getVillage());
					if (v != null && !v.isEmpty()) {
						u.villages.add(v);
					}
					if (c.ssdDistrictName == null) {
						c.ssdDistrictName = clean(a.getDistrictName());
					}
				}
			}
			int total = p.getTotalPages() == null ? page : p.getTotalPages();
			if (page >= total || p.getData() == null || p.getData().isEmpty()) {
				break;
			}
			page++;
		}
		return new ArrayList<>(byId.values());
	}

	private List<Unit> anmUnits(SsdMapRequest req, Context c) {
		String d = clean(req.getDistrictName());
		if (d == null || d.isEmpty()) {
			throw new SsdSyncException("districtName is required");
		}
		c.ssdDistrictName = d;
		List<Unit> out = new ArrayList<>();
		for (SsdAnm a : anmClient.fetchAll(false)) {
			if (!d.equalsIgnoreCase(clean(a.getDistrictName()))) {
				continue;
			}
			String kind = SsdAnmSyncService.mapDesignation(a.getDesgName());
			String id = trim(a.getEmpId());
			if (kind == null || id == null) {
				continue;
			}
			Unit u = new Unit();
			u.kind = kind;
			u.ssdId = id;
			u.name = clean(a.getEmpName());
			u.mobile = SsdAshaSyncService.normalizePhone(a.getContactNo());
			u.block = clean(a.getBphcName());
			u.facility = clean(a.getFacilityName());
			out.add(u);
		}
		return out;
	}

	/* ================================================================== */
	/* Masters */
	/* ================================================================== */

	private void resolveDistrict(Context c) {
		for (StateMasterForRole s : roleMaster.getAllState()) {
			if (s.getStateName() != null && s.getStateName().equalsIgnoreCase(stateName)) {
				c.stateId = s.getStateID();
			}
		}
		if (c.stateId == null) {
			throw new SsdSyncException("State " + stateName + " is not in the state master");
		}
		String n = norm(c.ssdDistrictName);
		M_District match = null;
		for (M_District d : locationMaster.getAllDistrictByStateId(c.stateId)) {
			String dn = norm(d.getDistrictName());
			if (dn.equals(n)) {
				match = d;
				break;
			}
			if (match == null && !n.isEmpty() && (dn.startsWith(n) || n.startsWith(dn))) {
				match = d;
			}
		}
		if (match == null) {
			throw new SsdSyncException("District '" + c.ssdDistrictName + "' from SSD is not in the district master");
		}
		c.districtId = match.getDistrictID();
		c.districtName = match.getDistrictName();
	}

	private void loadMasters(Context c, SsdMapRequest req) {
		c.facilities = mappingRepo.findActiveFacilitiesByDistrict(c.districtId);
		for (DistrictBlock b : mappingRepo.findBlocksByDistrict(c.districtId)) {
			c.blockNames.put(b.getBlockID(), b.getBlockName());
		}
		Set<Integer> fids = c.facilities.stream().map(M_Facility::getFacilityID).collect(Collectors.toSet());
		for (List<Integer> part : chunks(fids)) {
			mappingRepo.findVillagesByFacilities(part)
					.forEach(v -> c.villages.computeIfAbsent(v.getFacilityID(), k -> new ArrayList<>()).add(v));
		}
		c.maxLevel = facilityTypeRepo.findMaxLevelValueByProviderServiceMapID(req.getProviderServiceMapID());
		for (Integer id : new Integer[] { req.getAshaRoleID(), req.getAnmRoleID(), req.getChoRoleID() }) {
			if (id != null && !c.roles.containsKey(id)) {
				M_Role r = roleRepo.findByRoleID(id);
				if (r != null) {
					c.roles.put(id, r);
				}
			}
		}
	}

	/* ================================================================== */
	/* Helpers */
	/* ================================================================== */

	private static JsonObject output(Context c, List<SsdMapRow> rows, Map<String, Integer> counts) {
		JsonObject o = new JsonObject();
		o.addProperty("source", c.req == null ? null : c.req.getSource());
		o.addProperty("ssdDistrictName", c.ssdDistrictName);
		o.addProperty("districtID", c.districtId);
		o.addProperty("districtName", c.districtName);
		Map<String, Integer> s = new LinkedHashMap<>();
		for (String k : new String[] { SsdMapRow.MAPPED, SsdMapRow.READY, SsdMapRow.ADD_ASHAS, SsdMapRow.NO_USER,
				SsdMapRow.NO_ROLE, SsdMapRow.NO_FACILITY, SsdMapRow.AMBIGUOUS_FACILITY, SsdMapRow.NOT_SUB_CENTRE,
				SsdMapRow.NO_VILLAGES, SsdMapRow.MAPPED_ELSEWHERE, SsdMapRow.INACTIVE }) {
			s.put(k, 0);
		}
		int mappable = 0;
		int empIdUpdate = 0;
		for (SsdMapRow r : rows) {
			s.merge(r.getStatus(), 1, Integer::sum);
			mappable += r.isMappable() ? 1 : 0;
			empIdUpdate += r.isEmployeeIdUpdatable() ? 1 : 0;
		}
		JsonObject summary = new JsonObject();
		summary.addProperty("total", rows.size());
		summary.addProperty("mappable", mappable);
		summary.addProperty("employeeIdUpdate", empIdUpdate);
		s.forEach(summary::addProperty);
		o.add("summary", summary);
		if (counts != null) {
			JsonObject res = new JsonObject();
			counts.forEach(res::addProperty);
			o.add("result", res);
		}
		o.add("rows", new Gson().toJsonTree(rows));
		return o;
	}

	private static void set(SsdMapRow r, String status, boolean mappable, String message) {
		r.setStatus(status);
		r.setMappable(mappable);
		r.setMessage(message);
	}

	private static <T> List<List<T>> chunks(Collection<T> all) {
		List<List<T>> out = new ArrayList<>();
		List<T> cur = new ArrayList<>();
		for (T t : all) {
			cur.add(t);
			if (cur.size() == 500) {
				out.add(cur);
				cur = new ArrayList<>();
			}
		}
		if (!cur.isEmpty()) {
			out.add(cur);
		}
		return out;
	}

	private static final Set<String> TYPE_WORDS = Set.of("sc", "shc", "msc", "hsc", "phc", "mphc", "bphc", "chc",
			"uphc", "uchc", "sd", "sdch", "fru", "dh", "aam", "hwc", "sub", "centre", "center", "health", "notional");

	static String norm(String s) {
		return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
	}

	private static String core(String s) {
		return java.util.Arrays.stream(norm(s).split(" ")).filter(w -> !w.isEmpty() && !TYPE_WORDS.contains(w))
				.collect(Collectors.joining(" "));
	}

	private static String blockKey(String s) {
		if (s == null) {
			return "";
		}
		return java.util.Arrays.stream(norm(s.replaceAll("\\([^)]*\\)", "")).split(" "))
				.filter(w -> !w.isEmpty() && !Set.of("bphc", "block", "phc", "chc", "pt").contains(w))
				.collect(Collectors.joining(" "));
	}

	/** "Bishnupur one" ≈ "Bishnupur No 1". */
	static String villageKey(String s) {
		return norm(s).replaceAll("\\bno\\b", "").replaceAll("\\bone\\b", "1").replaceAll("\\btwo\\b", "2")
				.replaceAll("\\bthree\\b", "3").replaceAll("\\s+", "");
	}

	private static String clean(String s) {
		return s == null ? null : s.replaceAll("\\s+", " ").trim();
	}

	private static String trim(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}

	private static String rootMessage(Throwable e) {
		Throwable t = e;
		while (t.getCause() != null && t.getCause() != t) {
			t = t.getCause();
		}
		return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
	}
}
