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

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.iemr.admin.data.employeemaster.M_Designation;
import com.iemr.admin.data.employeemaster.M_Gender;
import com.iemr.admin.data.employeemaster.M_Title;
import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.data.employeemaster.M_UserDemographics;
import com.iemr.admin.data.locationmaster.M_District;
import com.iemr.admin.data.rolemaster.StateMasterForRole;
import com.iemr.admin.model.ssdsync.SsdAnm;
import com.iemr.admin.model.ssdsync.SsdAnmRow;
import com.iemr.admin.model.ssdsync.SsdAnmSyncRequest;
import com.iemr.admin.repo.employeemaster.M_DesignationRepo;
import com.iemr.admin.repo.ssdsync.SsdUserLookupRepo;
import com.iemr.admin.service.employeemaster.EmployeeMasterInter;
import com.iemr.admin.service.locationmaster.LocationMasterServiceInter;
import com.iemr.admin.service.rolemaster.Role_MasterInter;

/**
 * Sync ANMs / CHOs from the Assam SSD portal into m_User.
 *
 * <p>username = contact number = SSD phone, Employee ID = emp_id. While the SSD list
 * has no phone, such ANMs / CHOs are only matched (by Employee ID), not created. Designation: every "ANM…" → ssd.anm.designation-anm (ANM),
 * every "Community Health Officer…" → ssd.anm.designation-cho (CHO).
 * Like Bulk Upload / ASHA sync only m_User and m_UserDemographics are written.</p>
 *
 * <p>Matching:</p>
 * <ul>
 * <li>a user has Employee ID = emp_id → IN_SYSTEM;</li>
 * <li>username = emp_id with blank Employee ID → UPDATE_EMPLOYEE_ID (sync fills it),
 * with another Employee ID → UPDATE_EMPLOYEE_ID, changed only on request;</li>
 * <li>a user with the same first + last name and designation exists → NAME_MATCH:
 * not created by a normal sync; on request either linked (Employee ID set on that
 * user, when it has none) or created anyway;</li>
 * <li>otherwise → NEW (created).</li>
 * </ul>
 */
@Service
public class SsdAnmSyncService {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	private static final int MAX_LIMIT = 500;
	private static final int BATCH = 200;
	private static final Set<String> NAME_TITLES = Set.of("dr", "mrs", "mr", "ms", "miss", "smt", "shri", "sri",
			"kumari", "km", "md");
	private static final Set<String> FEMALE_TITLES = Set.of("mrs", "ms", "miss", "smt", "kumari", "km");
	private static final Set<String> MALE_TITLES = Set.of("mr", "shri", "sri", "md");

	@Value("${ssd.anm.designation-anm:ANM}")
	private String anmDesignation;

	@Value("${ssd.anm.designation-cho:CHO}")
	private String choDesignation;

	@Value("${ssd.anm.default-password:${ssd.asha.default-password:Test@123}}")
	private String defaultPassword;

	@Value("${ssd.anm.state-name:${ssd.asha.state-name:Assam}}")
	private String stateName;

	/** Gender when the name has no Mrs / Mr title: ANMs are female; CHO left blank unless configured. */
	@Value("${ssd.anm.gender-anm:Female}")
	private String anmGender;

	@Value("${ssd.anm.gender-cho:}")
	private String choGender;

	private final SsdAnmClient client;
	private final SsdUserLookupRepo userLookup;
	private final EmployeeMasterInter employeeMaster;
	private final M_DesignationRepo designationRepo;
	private final Role_MasterInter roleMaster;
	private final LocationMasterServiceInter locationMaster;
	private final TransactionTemplate tx;
	private final SsdServiceProviderResolver providerResolver;

	public SsdAnmSyncService(SsdAnmClient client, SsdUserLookupRepo userLookup, EmployeeMasterInter employeeMaster,
			M_DesignationRepo designationRepo, Role_MasterInter roleMaster, LocationMasterServiceInter locationMaster,
			PlatformTransactionManager transactionManager, SsdServiceProviderResolver providerResolver) {
		this.providerResolver = providerResolver;
		this.client = client;
		this.userLookup = userLookup;
		this.employeeMaster = employeeMaster;
		this.designationRepo = designationRepo;
		this.roleMaster = roleMaster;
		this.locationMaster = locationMaster;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/* ================================================================== */
	/* Districts in SSD (with counts) */
	/* ================================================================== */

	public String districts(boolean refresh) {
		List<SsdAnm> all = client.fetchAll(refresh);
		Map<String, int[]> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		for (SsdAnm a : all) {
			String d = clean(a.getDistrictName());
			if (d == null || d.isEmpty()) {
				continue;
			}
			int[] c = counts.computeIfAbsent(d, k -> new int[3]);
			c[0]++;
			String des = mapDesignation(a.getDesgName());
			if ("ANM".equals(des)) {
				c[1]++;
			} else if ("CHO".equals(des)) {
				c[2]++;
			}
		}
		JsonArray arr = new JsonArray();
		counts.forEach((name, c) -> {
			JsonObject o = new JsonObject();
			o.addProperty("districtName", name);
			o.addProperty("total", c[0]);
			o.addProperty("anm", c[1]);
			o.addProperty("cho", c[2]);
			arr.add(o);
		});
		JsonObject out = new JsonObject();
		out.addProperty("total", all.size());
		out.addProperty("loadedAt", client.getCachedAt());
		out.add("districts", arr);
		return out.toString();
	}

	/* ================================================================== */
	/* Preview: one page of a district, compared with m_User */
	/* ================================================================== */

	public String preview(String districtName, String designation, Integer page, Integer limit, boolean refresh) {
		List<SsdAnm> list = filtered(districtName, designation, refresh);
		int l = limit == null || limit < 1 ? 100 : Math.min(limit, MAX_LIMIT);
		int totalPages = Math.max(1, (list.size() + l - 1) / l);
		int p = page == null || page < 1 ? 1 : Math.min(page, totalPages);
		List<SsdAnm> slice = list.subList(Math.min((p - 1) * l, list.size()), Math.min(p * l, list.size()));
		Masters m = loadMasters();
		List<SsdAnmRow> rows = classify(slice, m, districtPhoneCounts(districtName));

		JsonObject out = pageInfo(districtName, designation, list.size(), p, l, totalPages);
		out.add("summary", summary(rows));
		out.add("rows", new Gson().toJsonTree(rows));
		return out.toString();
	}

	/* ================================================================== */
	/* Sync: one / selected / page / whole district */
	/* ================================================================== */

	public String sync(SsdAnmSyncRequest request, String createdBy) {
		if (request == null) {
			throw new SsdSyncException("Request body is required");
		}
		boolean replace = Boolean.TRUE.equals(request.getReplaceEmployeeId());
		boolean force = Boolean.TRUE.equals(request.getForceCreate());
		Set<String> only = new HashSet<>();
		if (request.getEmpIds() != null) {
			request.getEmpIds().stream().filter(x -> x != null && !x.isBlank()).forEach(x -> only.add(x.trim()));
		}
		if ((replace || force) && only.isEmpty()) {
			throw new SsdSyncException("empIds is required to update Employee IDs or create same-name users");
		}
		// replace / force need empIds; with allPages they are looked up in the whole district
		boolean allPages = Boolean.TRUE.equals(request.getAllPages());
		List<SsdAnm> list = filtered(request.getDistrictName(), request.getDesignation(), false);
		int l = request.getLimit() == null || request.getLimit() < 1 ? 100 : Math.min(request.getLimit(), MAX_LIMIT);
		int totalPages = Math.max(1, (list.size() + l - 1) / l);
		int p = request.getPage() == null || request.getPage() < 1 ? 1 : Math.min(request.getPage(), totalPages);
		List<SsdAnm> scope = allPages ? list
				: list.subList(Math.min((p - 1) * l, list.size()), Math.min(p * l, list.size()));
		if (!only.isEmpty()) {
			scope = scope.stream().filter(a -> only.contains(trim(a.getEmpId()))).collect(Collectors.toList());
		}

		Masters masters = loadMasters();
		String actor = createdBy == null || createdBy.isBlank() ? "SSD-Sync" : createdBy;
		SsdServiceProviderResolver.Resolved provider = providerResolver.resolve(request.getServiceProviderID(), createdBy);
		List<SsdAnmRow> processed = new ArrayList<>();
		Map<String, Integer> districtPhones = districtPhoneCounts(request.getDistrictName());
		// classify in batches against the database as it is now (earlier batches are committed)
		for (int i = 0; i < scope.size(); i += BATCH) {
			List<SsdAnm> batch = scope.subList(i, Math.min(i + BATCH, scope.size()));
			List<SsdAnmRow> rows = classify(batch, masters, districtPhones);
			for (int k = 0; k < rows.size(); k++) {
				SsdAnmRow row = rows.get(k);
				if (replace) {
					markForReplace(row);
				} else if (force) {
					markForForceCreate(row);
				}
				apply(row, batch.get(k), masters, provider, actor);
				processed.add(row);
			}
		}
		Set<String> seen = processed.stream().map(SsdAnmRow::getEmpId).collect(Collectors.toSet());
		for (String id : only) {
			if (!seen.contains(id)) {
				SsdAnmRow missing = new SsdAnmRow();
				missing.setEmpId(id);
				missing.setSyncResult("SKIPPED");
				missing.setMessage("emp_id " + id + " is not on page " + p + " of this district");
				processed.add(missing);
			}
		}

		JsonObject out = pageInfo(request.getDistrictName(), request.getDesignation(), list.size(), p, l, totalPages);
		out.addProperty("allPages", allPages);
		Map<String, Integer> counts = new LinkedHashMap<>();
		counts.put("CREATED", 0);
		counts.put("UPDATED", 0);
		counts.put("SKIPPED", 0);
		counts.put("FAILED", 0);
		processed.forEach(r -> counts.merge(r.getSyncResult(), 1, Integer::sum));
		JsonObject result = new JsonObject();
		counts.forEach(result::addProperty);
		result.addProperty("processed", processed.size());
		out.add("result", result);
		out.add("summary", summary(processed));
		out.add("rows", new Gson().toJsonTree(processed));
		return out.toString();
	}

	private static void markForReplace(SsdAnmRow row) {
		if (row.isEmployeeIdUpdatable()) {
			row.setAction(SsdAnmRow.NAME_MATCH.equals(row.getMatchStatus()) ? SsdAnmRow.ACTION_LINK
					: SsdAnmRow.ACTION_UPDATE_EMPLOYEE_ID);
			row.setSyncable(true);
		} else {
			row.setSyncable(false);
		}
	}

	private static void markForForceCreate(SsdAnmRow row) {
		if (row.isCreatableOnRequest()) {
			row.setAction(SsdAnmRow.ACTION_CREATE);
			row.setSyncable(true);
		} else {
			row.setSyncable(false);
		}
	}

	private void apply(SsdAnmRow row, SsdAnm ssd, Masters m, SsdServiceProviderResolver.Resolved provider,
			String actor) {
		if (!row.isSyncable()) {
			row.setSyncResult("SKIPPED");
			return;
		}
		try {
			String action = row.getAction();
			if (SsdAnmRow.ACTION_UPDATE_EMPLOYEE_ID.equals(action) || SsdAnmRow.ACTION_LINK.equals(action)) {
				String old = row.getExistingEmployeeId();
				Integer id = tx.execute(s -> setEmployeeId(row, actor));
				row.setSyncResult("UPDATED");
				row.setSyncedUserId(id);
				row.setMessage("Employee ID of username " + row.getExistingUserName()
						+ (old == null ? " set to " : " changed from " + old + " to ") + row.getEmpId());
			} else if (SsdAnmRow.ACTION_CREATE.equals(action)) {
				if (provider.id == null) {
					throw new SsdSyncException(provider.error);
				}
				Integer id = tx.execute(s -> createUser(row, ssd, m, provider.id, actor));
				row.setSyncResult("CREATED");
				row.setSyncedUserId(id);
				row.setExistingUserId(id);
				row.setExistingUserName(row.getEmpId());
				row.setMessage("User created with username " + row.getEmpId() + " (Employee ID), contact "
						+ row.getMobile());
			}
			row.setInSystem(true);
			row.setSyncable(false);
			row.setEmployeeIdUpdatable(false);
			row.setCreatableOnRequest(false);
			row.setExistingEmployeeId(row.getEmpId());
			row.setAction(SsdAnmRow.ACTION_NONE);
			row.setMatchStatus(SsdAnmRow.IN_SYSTEM);
		} catch (SsdSyncException e) {
			row.setSyncResult("SKIPPED");
			row.setMessage(e.getMessage());
		} catch (Exception e) {
			logger.error("SSD ANM/CHO sync failed for emp_id " + row.getEmpId(), e);
			row.setSyncResult("FAILED");
			row.setMessage("Could not save: " + rootMessage(e));
		}
	}

	private Integer setEmployeeId(SsdAnmRow row, String actor) {
		M_User1 user = userLookup.findById(row.getExistingUserId())
				.orElseThrow(() -> new SsdSyncException("User " + row.getExistingUserId() + " no longer exists"));
		if (Boolean.TRUE.equals(user.getDeleted())) {
			throw new SsdSyncException("User " + user.getUserName() + " is deleted");
		}
		String current = trim(user.getEmployeeID());
		if (current != null && !current.equals(row.getExistingEmployeeId()) && !current.equals(row.getEmpId())) {
			throw new SsdSyncException("User " + user.getUserName() + " now has Employee ID " + current);
		}
		if (!userLookup.findActiveByEmployeeIds(List.of(row.getEmpId())).stream()
				.allMatch(u -> u.getUserID().equals(user.getUserID()))) {
			throw new SsdSyncException("Employee ID " + row.getEmpId() + " is already used by another user");
		}
		user.setEmployeeID(row.getEmpId());
		user.setModifiedBy(actor);
		return userLookup.save(user).getUserID();
	}

	private Integer createUser(SsdAnmRow row, SsdAnm ssd, Masters m, Integer serviceProviderID, String actor) {
		if (row.getMobile() == null) {
			throw new SsdSyncException("Phone number not present in SSD list; it is needed as the contact number");
		}
		// username = Employee ID; contact number = SSD phone and must be unique
		if (!userLookup.findActiveByUserNames(List.of(row.getEmpId())).isEmpty()) {
			throw new SsdSyncException("Username " + row.getEmpId() + " already exists");
		}
		if (!userLookup.findActiveByEmployeeIds(List.of(row.getEmpId())).isEmpty()) {
			throw new SsdSyncException("Employee ID " + row.getEmpId() + " already exists");
		}
		SsdAshaSyncService.requireContactFree(userLookup, row.getMobile());
		boolean anm = "ANM".equals(row.getDesignation());
		M_Designation des = anm ? m.anm : m.cho;
		NameParts name = splitName(ssd.getEmpName(), m);

		M_User1 u = new M_User1();
		u.setTitleID(name.titleId);
		u.setFirstName(name.first);
		u.setMiddleName(name.middle);
		u.setLastName(name.last);
		Integer genderId = name.female ? m.female : name.male ? m.male : anm ? m.anmGenderId : m.choGenderId;
		u.setGenderID(genderId == null ? null : genderId.shortValue());
		u.setDesignationID(des.getDesignationID());
		u.setDesignationName(des.getDesignationName());
		u.setUserName(row.getEmpId());
		u.setContactNo(row.getMobile());
		u.setEmergencyContactNo(SsdAshaSyncService.emergencyOr(ssd.getEmergencyContactNo(), row.getMobile()));
		u.setEmployeeID(row.getEmpId());
		u.setPassword(hashPassword(defaultPassword));
		u.setStatusID(2);
		u.setDeleted(false);
		u.setServiceProviderID(serviceProviderID);
		u.setCreatedBy(actor);
		u.setModifiedBy(actor);
		u.setRemarks(clip("Synced from SSD (" + clean(ssd.getDesgName()) + ", " + clean(ssd.getBphcName()) + " / "
				+ clean(ssd.getFacilityName()) + ")", 255));
		M_User1 saved = employeeMaster.saveBulkUserEmployee(u);

		M_UserDemographics demo = new M_UserDemographics();
		demo.setUserID(saved.getUserID());
		demo.setCountryID(91);
		String[] addr = SsdAshaSyncService.splitAddress(join(clean(ssd.getFacilityName()), clean(ssd.getBphcName())));
		Integer districtId = m.districtId(clean(ssd.getDistrictName()));
		demo.setAddressLine1(addr[0]);
		demo.setAddressLine2(addr[1]);
		demo.setStateID(m.stateId);
		demo.setDistrictID(districtId);
		demo.setPermAddressLine1(addr[0]);
		demo.setPermAddressLine2(addr[1]);
		demo.setPermStateID(m.stateId);
		demo.setPermDistrictID(districtId);
		demo.setIsPresent(true);
		demo.setIsPermanent(true);
		demo.setCreatedBy(actor);
		employeeMaster.saveDemography(demo);
		return saved.getUserID();
	}

	/* ================================================================== */
	/* Matching */
	/* ================================================================== */

	List<SsdAnmRow> classify(List<SsdAnm> data, Masters m) {
		return classify(data, m, null);
	}

	/** Phone counts over a whole district, so a phone shared across pages is caught too. */
	private Map<String, Integer> districtPhoneCounts(String districtName) {
		Map<String, Integer> counts = new HashMap<>();
		for (SsdAnm a : filtered(districtName, null, false)) {
			String ph = SsdAshaSyncService.normalizePhone(a.getContactNo());
			if (ph != null) {
				counts.merge(ph, 1, Integer::sum);
			}
		}
		return counts;
	}

	List<SsdAnmRow> classify(List<SsdAnm> data, Masters m, Map<String, Integer> districtPhones) {
		List<SsdAnmRow> rows = new ArrayList<>();
		if (data == null || data.isEmpty()) {
			return rows;
		}
		Set<String> ids = new HashSet<>();
		Set<String> phones = new HashSet<>();
		Set<String> nameKeys = new HashSet<>();
		Map<String, Integer> phoneCount = new HashMap<>();
		for (SsdAnm a : data) {
			String id = trim(a.getEmpId());
			if (id != null) {
				ids.add(id);
			}
			String ph = SsdAshaSyncService.normalizePhone(a.getContactNo());
			if (ph != null) {
				phones.add(ph);
				phoneCount.merge(ph, 1, Integer::sum);
			}
			String k = nameKey(a.getEmpName());
			if (k != null) {
				nameKeys.add(k);
			}
		}
		Map<String, List<M_User1>> byEmpId = new HashMap<>();
		Map<String, M_User1> byUserName = new HashMap<>();
		Map<String, M_User1> byContact = new HashMap<>();
		Map<String, List<M_User1>> byName = new HashMap<>();
		if (!ids.isEmpty()) {
			userLookup.findActiveByEmployeeIds(ids)
					.forEach(u -> byEmpId.computeIfAbsent(u.getEmployeeID().trim(), x -> new ArrayList<>()).add(u));
		}
		Set<String> userNames = new HashSet<>(phones);
		userNames.addAll(ids);
		if (!userNames.isEmpty()) {
			// username = Employee ID for new users; older users may have username = phone
			userLookup.findActiveByUserNames(userNames).forEach(u -> byUserName.put(u.getUserName(), u));
		}
		if (!phones.isEmpty()) {
			userLookup.findActiveByContactNos(phones).forEach(u -> byContact.putIfAbsent(u.getContactNo(), u));
		}
		if (!nameKeys.isEmpty()) {
			Map<Integer, String> desById = Map.of(m.anm.getDesignationID(), "ANM", m.cho.getDesignationID(), "CHO");
			userLookup.findActiveByDesignationAndNameKeys(desById.keySet(), nameKeys)
					.forEach(u -> byName.computeIfAbsent(desById.get(u.getDesignationID()) + "|"
							+ (clean(u.getFirstName()) + " " + clean(nz(u.getLastName()))).trim().toLowerCase(Locale.ROOT),
							x -> new ArrayList<>()).add(u));
		}

		for (SsdAnm a : data) {
			SsdAnmRow r = baseRow(a);
			String id = r.getEmpId();
			String ph = r.getMobile();
			List<M_User1> withId = id == null ? List.of() : byEmpId.getOrDefault(id, List.of());
			M_User1 byPhone = ph == null ? null : byUserName.get(ph);
			M_User1 byIdName = id == null ? null : byUserName.get(id);

			if (id == null || r.getName() == null || r.getName().isEmpty()) {
				not(r, SsdAnmRow.INVALID, "emp_id or name is missing in SSD");
			} else if (withId.size() > 1) {
				existing(r, withId.get(0));
				not(r, SsdAnmRow.DUPLICATE_EMPLOYEE_ID, "Employee ID " + id + " is used by " + withId.size()
						+ " users: " + withId.stream().map(M_User1::getUserName).collect(Collectors.joining(", ")));
			} else if (withId.size() == 1) {
				M_User1 u = withId.get(0);
				existing(r, u);
				not(r, SsdAnmRow.IN_SYSTEM, "Already in system (Employee ID " + id + ", username " + u.getUserName()
						+ ")");
			} else if (byIdName != null) {
				// username = Employee ID but the Employee ID field is blank / different
				existing(r, byIdName);
				r.setMatchStatus(SsdAnmRow.UPDATE_EMPLOYEE_ID);
				r.setEmployeeIdUpdatable(true);
				if (r.getExistingEmployeeId() == null) {
					r.setAction(SsdAnmRow.ACTION_UPDATE_EMPLOYEE_ID);
					r.setSyncable(true);
					r.setMessage("Username " + id + " has no Employee ID; sync will add " + id);
				} else {
					r.setAction(SsdAnmRow.ACTION_NONE);
					r.setMessage("Username " + id + " has Employee ID " + r.getExistingEmployeeId()
							+ "; use Update Employee ID to change it to " + id);
				}
			} else if (byPhone != null) {
				existing(r, byPhone);
				r.setMatchStatus(SsdAnmRow.UPDATE_EMPLOYEE_ID);
				r.setEmployeeIdUpdatable(true);
				if (r.getExistingEmployeeId() == null) {
					r.setAction(SsdAnmRow.ACTION_UPDATE_EMPLOYEE_ID);
					r.setSyncable(true);
					r.setMessage("Username " + ph + " has no Employee ID; sync will add " + id);
				} else {
					r.setAction(SsdAnmRow.ACTION_NONE);
					r.setMessage("Username " + ph + " has Employee ID " + r.getExistingEmployeeId()
							+ "; use Update Employee ID to change it to " + id);
				}
			} else if (r.getDesignation() == null) {
				not(r, SsdAnmRow.UNKNOWN_DESIGNATION,
						"SSD designation '" + r.getSsdDesignation() + "' is not ANM / CHO; not created");
			} else if (ph != null && (districtPhones != null ? districtPhones : phoneCount).getOrDefault(ph, 0) > 1) {
				not(r, SsdAnmRow.DUPLICATE_PHONE, "Phone " + ph + " belongs to "
						+ (districtPhones != null ? districtPhones : phoneCount).get(ph)
						+ " ANMs / CHOs in SSD; fix it in SSD first");
			} else if (ph != null && byContact.containsKey(ph)) {
				M_User1 c = byContact.get(ph);
				existing(r, c);
				r.setInSystem(false);
				not(r, SsdAnmRow.CONTACT_IN_USE, "Phone " + ph + " is already the contact number of username "
						+ c.getUserName() + "; contact number must be unique, not created");
			} else {
				String k = nameKey(a.getEmpName());
				List<M_User1> same = k == null ? List.of() : byName.getOrDefault(r.getDesignation() + "|" + k, List.of());
				if (!same.isEmpty()) {
					M_User1 u = same.get(0);
					existing(r, u);
					r.setInSystem(false);
					not(r, SsdAnmRow.NAME_MATCH, "");
					r.setCreatableOnRequest(ph != null);
					String create = ph != null ? ", or create a new user" : "; phone number not present in SSD list, so it cannot be created";
					if (same.size() == 1 && trim(u.getEmployeeID()) == null) {
						r.setEmployeeIdUpdatable(true);
						r.setMessage(r.getDesignation() + " with the same name exists (username " + u.getUserName()
								+ ", no Employee ID). Link it" + create);
					} else {
						r.setMessage(same.size() + " " + r.getDesignation() + "(s) with the same name exist ("
								+ same.stream().map(x -> x.getUserName()
										+ (trim(x.getEmployeeID()) == null ? "" : " / " + x.getEmployeeID().trim()))
										.collect(Collectors.joining(", "))
								+ "). Check" + create);
					}
				} else if (ph == null) {
					not(r, SsdAnmRow.NO_PHONE, r.getSsdPhone() == null || r.getSsdPhone().isEmpty()
							? "Phone number not present in SSD list; not created"
							: "Phone '" + r.getSsdPhone() + "' in SSD list is not a valid mobile number; not created");
				} else {
					r.setMatchStatus(SsdAnmRow.NEW);
					r.setAction(SsdAnmRow.ACTION_CREATE);
					r.setSyncable(true);
					r.setMessage("Not in system; sync will create username " + id + " (" + r.getDesignation()
							+ ", Employee ID " + id + ", contact " + ph + ")");
				}
			}
			rows.add(r);
		}
		return rows;
	}

	private static void existing(SsdAnmRow r, M_User1 u) {
		r.setInSystem(true);
		r.setExistingUserId(u.getUserID());
		r.setExistingUserName(u.getUserName());
		r.setExistingEmployeeId(trim(u.getEmployeeID()));
		r.setExistingName(fullName(u));
		r.setExistingDesignation(u.getDesignationName());
	}

	private static void not(SsdAnmRow r, String status, String message) {
		r.setMatchStatus(status);
		r.setAction(SsdAnmRow.ACTION_NONE);
		r.setSyncable(false);
		r.setMessage(message);
	}

	private static SsdAnmRow baseRow(SsdAnm a) {
		SsdAnmRow r = new SsdAnmRow();
		r.setEmpId(trim(a.getEmpId()));
		r.setMobile(SsdAshaSyncService.normalizePhone(a.getContactNo()));
		r.setSsdPhone(clean(a.getContactNo()));
		r.setName(clean(a.getEmpName()));
		r.setSsdDesignation(clean(a.getDesgName()));
		r.setDesignation(mapDesignation(a.getDesgName()));
		r.setDistrictName(clean(a.getDistrictName()));
		r.setBphcName(clean(a.getBphcName()));
		r.setFacilityName(clean(a.getFacilityName()));
		r.setStatusWork(clean(a.getStatusWork()));
		return r;
	}

	/** "ANM", "ANM (RBSK)", "ANM (NUHM)", "ANM (NRC)" → ANM; "Community Health Officer…" → CHO. */
	static String mapDesignation(String desg) {
		String d = clean(desg);
		if (d == null) {
			return null;
		}
		String l = d.toLowerCase(Locale.ROOT);
		if (l.equals("anm") || l.startsWith("anm ") || l.startsWith("anm(")) {
			return "ANM";
		}
		if (l.startsWith("community health officer") || l.equals("cho") || l.startsWith("cho ")) {
			return "CHO";
		}
		return null;
	}

	/** SSD list of a district (and designation), sorted by block, facility, name. */
	private List<SsdAnm> filtered(String districtName, String designation, boolean refresh) {
		String d = clean(districtName);
		if (d == null || d.isEmpty()) {
			throw new SsdSyncException("districtName is required");
		}
		String des = designation == null || designation.isBlank() || "ALL".equalsIgnoreCase(designation) ? null
				: designation.trim().toUpperCase(Locale.ROOT);
		return client.fetchAll(refresh).stream().filter(a -> d.equalsIgnoreCase(clean(a.getDistrictName())))
				.filter(a -> des == null || des.equals(mapDesignation(a.getDesgName())))
				.sorted(Comparator.comparing((SsdAnm a) -> nz(clean(a.getBphcName())).toLowerCase(Locale.ROOT))
						.thenComparing(a -> nz(clean(a.getFacilityName())).toLowerCase(Locale.ROOT))
						.thenComparing(a -> nz(clean(a.getEmpName())).toLowerCase(Locale.ROOT))
						.thenComparing(a -> nz(a.getEmpId())))
				.collect(Collectors.toList());
	}

	/* ================================================================== */
	/* Masters and helpers */
	/* ================================================================== */

	static final class Masters {
		M_Designation anm;
		M_Designation cho;
		Integer female;
		Integer male;
		Integer anmGenderId;
		Integer choGenderId;
		Integer stateId;
		Map<String, Integer> districts = new HashMap<>();
		Map<String, Integer> titles = new HashMap<>();

		Integer districtId(String name) {
			return name == null ? null : districts.get(name.toLowerCase(Locale.ROOT));
		}
	}

	private static final class NameParts {
		Integer titleId;
		boolean female;
		boolean male;
		String first;
		String middle;
		String last;
	}

	private Masters loadMasters() {
		Masters m = new Masters();
		m.anm = designation(anmDesignation);
		m.cho = designation(choDesignation);
		for (M_Gender g : employeeMaster.getAllGender()) {
			String n = g.getGenderName() == null ? "" : g.getGenderName().trim();
			if (n.equalsIgnoreCase("Female")) {
				m.female = g.getGenderID();
			} else if (n.equalsIgnoreCase("Male")) {
				m.male = g.getGenderID();
			}
			if (anmGender != null && n.equalsIgnoreCase(anmGender.trim())) {
				m.anmGenderId = g.getGenderID();
			}
			if (choGender != null && !choGender.isBlank() && n.equalsIgnoreCase(choGender.trim())) {
				m.choGenderId = g.getGenderID();
			}
		}
		for (M_Title t : employeeMaster.getAllTitle()) {
			if (t.getTitleName() != null) {
				m.titles.put(t.getTitleName().trim().replace(".", "").toLowerCase(Locale.ROOT), t.getTitleID());
			}
		}
		for (StateMasterForRole s : roleMaster.getAllState()) {
			if (s.getStateName() != null && s.getStateName().equalsIgnoreCase(stateName)) {
				m.stateId = s.getStateID();
			}
		}
		if (m.stateId != null) {
			for (M_District dist : locationMaster.getAllDistrictByStateId(m.stateId)) {
				if (dist.getDistrictName() != null) {
					m.districts.put(dist.getDistrictName().trim().toLowerCase(Locale.ROOT), dist.getDistrictID());
				}
			}
		}
		return m;
	}

	private M_Designation designation(String name) {
		List<M_Designation> des = designationRepo.findByDesignationName(name);
		if (des == null || des.isEmpty()) {
			throw new SsdSyncException("Designation '" + name + "' is not in m_designation");
		}
		return des.get(0);
	}

	/** Name words without titles / dots. */
	private static List<String> nameWords(String raw) {
		String s = clean(raw);
		List<String> out = new ArrayList<>();
		if (s == null) {
			return out;
		}
		for (String w : s.replace(".", ". ").split(" ")) {
			String p = w.replaceAll("[.,]+", "").trim();
			if (!p.isEmpty()) {
				out.add(p);
			}
		}
		while (out.size() > 1 && NAME_TITLES.contains(out.get(0).toLowerCase(Locale.ROOT))) {
			out.remove(0);
		}
		return out;
	}

	/** "first last" in lower case, as matched against m_User. */
	static String nameKey(String raw) {
		List<String> w = nameWords(raw);
		if (w.isEmpty()) {
			return null;
		}
		String k = w.size() == 1 ? w.get(0) : w.get(0) + " " + w.get(w.size() - 1);
		return k.toLowerCase(Locale.ROOT);
	}

	private static NameParts splitName(String raw, Masters m) {
		NameParts n = new NameParts();
		String s = clean(raw);
		if (s != null) {
			String first = s.split(" ")[0].replaceAll("[.,]+", "").toLowerCase(Locale.ROOT);
			if (NAME_TITLES.contains(first)) {
				n.titleId = m.titles.get(first);
				n.female = FEMALE_TITLES.contains(first);
				n.male = MALE_TITLES.contains(first);
			}
		}
		List<String> rest = nameWords(raw);
		if (rest.isEmpty()) {
			n.first = "SSD";
			return n;
		}
		n.first = clip(cap(rest.get(0)), 50);
		if (rest.size() > 1) {
			n.last = clip(cap(rest.get(rest.size() - 1)), 50);
		}
		if (rest.size() > 2) {
			n.middle = clip(rest.subList(1, rest.size() - 1).stream().map(SsdAnmSyncService::cap)
					.collect(Collectors.joining(" ")), 50);
		}
		return n;
	}

	/** "KHIRADA" → "Khirada"; mixed case names are kept. */
	private static String cap(String w) {
		if (w == null || w.isEmpty() || !w.equals(w.toUpperCase(Locale.ROOT))) {
			return w;
		}
		return w.charAt(0) + w.substring(1).toLowerCase(Locale.ROOT);
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}

	private static String trim(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}

	static String clean(String s) {
		return s == null ? null : s.replaceAll("\\s+", " ").trim();
	}

	private static String clip(String s, int max) {
		return s == null || s.length() <= max ? s : s.substring(0, max);
	}

	private static String join(String a, String b) {
		if (a == null || a.isEmpty()) {
			return b;
		}
		return b == null || b.isEmpty() ? a : a + ", " + b;
	}

	private static String fullName(M_User1 u) {
		StringBuilder b = new StringBuilder();
		for (String p : new String[] { u.getFirstName(), u.getMiddleName(), u.getLastName() }) {
			if (p != null && !p.isBlank()) {
				b.append(b.length() == 0 ? "" : " ").append(p.trim());
			}
		}
		return b.toString();
	}

	private static String rootMessage(Throwable e) {
		Throwable t = e;
		while (t.getCause() != null && t.getCause() != t) {
			t = t.getCause();
		}
		return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
	}

	private static JsonObject pageInfo(String districtName, String designation, int total, int page, int limit,
			int totalPages) {
		JsonObject o = new JsonObject();
		o.addProperty("districtName", clean(districtName));
		o.addProperty("designation", designation == null || designation.isBlank() ? "ALL" : designation);
		o.addProperty("districtTotalCount", total);
		o.addProperty("page", page);
		o.addProperty("limit", limit);
		o.addProperty("totalPages", totalPages);
		return o;
	}

	private static JsonObject summary(List<SsdAnmRow> rows) {
		Map<String, Integer> c = new LinkedHashMap<>();
		for (String s : new String[] { SsdAnmRow.IN_SYSTEM, SsdAnmRow.UPDATE_EMPLOYEE_ID, SsdAnmRow.NEW,
				SsdAnmRow.NAME_MATCH, SsdAnmRow.NO_PHONE, SsdAnmRow.NEED_PHONE_UPDATE, SsdAnmRow.CONTACT_IN_USE,
				SsdAnmRow.DUPLICATE_PHONE, SsdAnmRow.DUPLICATE_EMPLOYEE_ID, SsdAnmRow.UNKNOWN_DESIGNATION,
				SsdAnmRow.INVALID }) {
			c.put(s, 0);
		}
		int inSystem = 0;
		int syncable = 0;
		int updatable = 0;
		int anm = 0;
		int cho = 0;
		for (SsdAnmRow r : rows) {
			if (r.getMatchStatus() != null) {
				c.merge(r.getMatchStatus(), 1, Integer::sum);
			}
			inSystem += r.isInSystem() ? 1 : 0;
			syncable += r.isSyncable() ? 1 : 0;
			updatable += r.isEmployeeIdUpdatable() ? 1 : 0;
			anm += "ANM".equals(r.getDesignation()) ? 1 : 0;
			cho += "CHO".equals(r.getDesignation()) ? 1 : 0;
		}
		JsonObject o = new JsonObject();
		o.addProperty("total", rows.size());
		o.addProperty("inSystem", inSystem);
		o.addProperty("notInSystem", rows.size() - inSystem);
		o.addProperty("syncable", syncable);
		o.addProperty("employeeIdUpdatable", updatable);
		o.addProperty("anm", anm);
		o.addProperty("cho", cho);
		c.forEach(o::addProperty);
		return o;
	}

	/** Same PBKDF2WithHmacSHA512 format as Bulk Upload: iterations:saltHex:hashHex. */
	private static String hashPassword(String password) {
		try {
			int iterations = 1001;
			byte[] salt = new byte[16];
			new SecureRandom().nextBytes(salt);
			PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 512);
			byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).getEncoded();
			return iterations + ":" + toHex(salt) + ":" + toHex(hash);
		} catch (Exception e) {
			throw new IllegalStateException("Unable to hash the default password", e);
		}
	}

	private static String toHex(byte[] array) {
		String hex = new BigInteger(1, array).toString(16);
		int padding = array.length * 2 - hex.length();
		return padding > 0 ? "0".repeat(padding) + hex : hex;
	}
}
