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
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.iemr.admin.data.employeemaster.M_Designation;
import com.iemr.admin.data.employeemaster.M_Gender;
import com.iemr.admin.data.employeemaster.M_Title;
import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.data.employeemaster.M_UserDemographics;
import com.iemr.admin.data.locationmaster.M_District;
import com.iemr.admin.data.rolemaster.StateMasterForRole;
import com.iemr.admin.model.ssdsync.SsdAsha;
import com.iemr.admin.model.ssdsync.SsdAshaPage;
import com.iemr.admin.model.ssdsync.SsdAshaRow;
import com.iemr.admin.model.ssdsync.SsdSyncRequest;
import com.iemr.admin.repo.employeemaster.M_DesignationRepo;
import com.iemr.admin.repo.ssdsync.SsdUserLookupRepo;
import com.iemr.admin.service.employeemaster.EmployeeMasterInter;
import com.iemr.admin.service.locationmaster.LocationMasterServiceInter;
import com.iemr.admin.service.rolemaster.Role_MasterInter;

/**
 * Brings ASHAs from the Assam SSD portal into m_User.
 *
 * <p>Mapping: asha_mcts_emp_id → EmployeeID and UserName, contact_no → ContactNo (must not be
 * another user's contact number or username), emergency number from SSD when sent, else
 * contact_no → EmergencyContactNo, designation = ASHA (ssd.asha.designation), gender Female,
 * password = ssd.asha.default-password (hashed like Bulk Upload). Like Bulk Upload,
 * only m_User and m_UserDemographics are written; role / facility mapping is done
 * later from the existing screens.</p>
 *
 * <p>Matching rules (mobile = username, MCTS id = Employee ID):</p>
 * <ul>
 * <li>username = mobile and same Employee ID → IN_SYSTEM, nothing to do;</li>
 * <li>username = mobile and Employee ID empty → UPDATE_EMPLOYEE_ID (sync fills it);</li>
 * <li>username = mobile with a different Employee ID → EMPLOYEE_ID_MISMATCH, not synced by a
 * normal sync; if no other user has the MCTS id it can be replaced on request
 * (replaceEmployeeId = true with the MCTS ids);</li>
 * <li>Employee ID found on a user with another username → NEED_PHONE_UPDATE, not synced
 * ("Need to update phone number");</li>
 * <li>neither found → NEW (created), unless the mobile is another user's contact number,
 * the ASHA is inactive in SSD, or the data is invalid / duplicated.</li>
 * </ul>
 */
@Service
public class SsdAshaSyncService {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	private static final int MAX_LIMIT = 500;

	@Value("${ssd.asha.designation:ASHA}")
	private String designationName;

	@Value("${ssd.asha.default-password:Test@123}")
	private String defaultPassword;

	@Value("${ssd.asha.state-name:Assam}")
	private String stateName;

	@Value("${ssd.asha.gender:Female}")
	private String genderName;

	private final SsdAshaClient client;
	private final SsdUserLookupRepo userLookup;
	private final EmployeeMasterInter employeeMaster;
	private final M_DesignationRepo designationRepo;
	private final Role_MasterInter roleMaster;
	private final LocationMasterServiceInter locationMaster;
	private final TransactionTemplate tx;
	private final SsdServiceProviderResolver providerResolver;

	public SsdAshaSyncService(SsdAshaClient client, SsdUserLookupRepo userLookup, EmployeeMasterInter employeeMaster,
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
	/* Preview: SSD list compared with m_User */
	/* ================================================================== */

	public String preview(Integer distId, Integer page, Integer limit) {
		int d = requireDistrict(distId);
		int p = page == null || page < 1 ? 1 : page;
		int l = limit == null || limit < 1 ? 100 : Math.min(limit, MAX_LIMIT);
		SsdAshaPage ssd = client.fetchPage(d, p, l);
		List<SsdAshaRow> rows = classify(ssd.getData());

		JsonObject out = pageInfo(ssd, d, p, l);
		out.add("summary", summary(rows));
		out.add("rows", new Gson().toJsonTree(rows));
		return out.toString();
	}

	/* ================================================================== */
	/* Sync: one / selected / whole page / every page */
	/* ================================================================== */

	public String sync(SsdSyncRequest request, String createdBy) {
		if (request == null) {
			throw new SsdSyncException("Request body is required");
		}
		int d = requireDistrict(request.getDistId());
		int l = request.getLimit() == null || request.getLimit() < 1 ? 100 : Math.min(request.getLimit(), MAX_LIMIT);
		boolean replace = Boolean.TRUE.equals(request.getReplaceEmployeeId());
		if (replace && (request.getMctsIds() == null
				|| request.getMctsIds().stream().allMatch(x -> x == null || x.isBlank()))) {
			throw new SsdSyncException("mctsIds is required to update Employee IDs");
		}
		// replace needs mctsIds; with allPages they are looked up in the whole district
		boolean allPages = Boolean.TRUE.equals(request.getAllPages());
		int firstPage = allPages ? 1 : (request.getPage() == null || request.getPage() < 1 ? 1 : request.getPage());
		Set<String> only = new HashSet<>();
		// mctsIds with allPages: those ASHAs wherever they are in the district (register from SSD Mapping)
		if (request.getMctsIds() != null) {
			request.getMctsIds().stream().filter(x -> x != null && !x.isBlank()).forEach(x -> only.add(x.trim()));
		}
		Masters masters = loadMasters();
		String actor = createdBy == null || createdBy.isBlank() ? "SSD-Sync" : createdBy;
		SsdServiceProviderResolver.Resolved provider = providerResolver.resolve(request.getServiceProviderID(), createdBy);

		List<SsdAshaRow> processed = new ArrayList<>();
		SsdAshaPage first = null;
		int page = firstPage;
		while (true) {
			SsdAshaPage ssd = client.fetchPage(d, page, l);
			if (first == null) {
				first = ssd;
			}
			// classify against the database as it is now (earlier pages are already committed)
			for (SsdAshaRow row : classify(ssd.getData())) {
				if (!only.isEmpty() && !only.contains(row.getMctsId())) {
					continue;
				}
				if (replace) {
					markForReplace(row);
				}
				apply(row, findSsd(ssd.getData(), row), masters, provider, actor);
				processed.add(row);
			}
			int totalPages = ssd.getTotalPages() == null ? page : ssd.getTotalPages();
			if (!allPages || page >= totalPages || ssd.getData() == null || ssd.getData().isEmpty()) {
				break;
			}
			page++;
		}
		if (!only.isEmpty()) {
			Set<String> seen = new HashSet<>();
			processed.forEach(r -> seen.add(r.getMctsId()));
			for (String id : only) {
				if (!seen.contains(id)) {
					SsdAshaRow missing = new SsdAshaRow();
					missing.setMctsId(id);
					missing.setSyncResult("SKIPPED");
					missing.setMessage("MCTS ID " + id + (allPages ? " is not in this SSD district"
							: " is not on SSD page " + firstPage));
					processed.add(missing);
				}
			}
		}

		JsonObject out = pageInfo(first, d, firstPage, l);
		out.addProperty("allPages", allPages);
		JsonObject result = new JsonObject();
		Map<String, Integer> counts = new LinkedHashMap<>();
		counts.put("CREATED", 0);
		counts.put("UPDATED", 0);
		counts.put("SKIPPED", 0);
		counts.put("FAILED", 0);
		processed.forEach(r -> counts.merge(r.getSyncResult(), 1, Integer::sum));
		counts.forEach(result::addProperty);
		result.addProperty("processed", processed.size());
		out.add("result", result);
		out.add("summary", summary(processed));
		out.add("rows", new Gson().toJsonTree(processed));
		return out.toString();
	}

	/** Creates or updates one classified row in its own transaction and records the outcome on it. */
	private void apply(SsdAshaRow row, SsdAsha ssd, Masters masters, SsdServiceProviderResolver.Resolved provider,
			String actor) {
		if (!row.isSyncable()) {
			row.setSyncResult("SKIPPED");
			return;
		}
		try {
			if (SsdAshaRow.ACTION_REPLACE_EMPLOYEE_ID.equals(row.getAction())) {
				String old = row.getExistingEmployeeId();
				Integer id = tx.execute(s -> updateEmployeeId(row, actor));
				row.setSyncResult("UPDATED");
				row.setSyncedUserId(id);
				row.setMessage("Employee ID of username " + row.getExistingUserName() + " changed from " + old
						+ " to " + row.getMctsId());
			} else if (SsdAshaRow.ACTION_UPDATE_EMPLOYEE_ID.equals(row.getAction())) {
				Integer id = tx.execute(s -> updateEmployeeId(row, actor));
				row.setSyncResult("UPDATED");
				row.setSyncedUserId(id);
				row.setMessage("Employee ID " + row.getMctsId() + " added to username " + row.getExistingUserName());
			} else if (SsdAshaRow.ACTION_CREATE.equals(row.getAction())) {
				if (provider.id == null) {
					throw new SsdSyncException(provider.error);
				}
				Integer id = tx.execute(s -> createUser(row, ssd, masters, provider.id, actor));
				row.setSyncResult("CREATED");
				row.setSyncedUserId(id);
				row.setExistingUserName(row.getMctsId());
				row.setMessage("User created with username " + row.getMctsId() + " (contact " + row.getMobile() + ")");
			}
			row.setInSystem(true);
			row.setSyncable(false);
			row.setEmployeeIdUpdatable(false);
			row.setExistingEmployeeId(row.getMctsId());
			row.setAction(SsdAshaRow.ACTION_NONE);
			row.setMatchStatus(SsdAshaRow.IN_SYSTEM);
		} catch (SsdSyncException e) {
			row.setSyncResult("SKIPPED");
			row.setMessage(e.getMessage());
		} catch (Exception e) {
			logger.error("SSD sync failed for MCTS ID " + row.getMctsId(), e);
			row.setSyncResult("FAILED");
			row.setMessage("Could not save: " + rootMessage(e));
		}
	}

	private Integer updateEmployeeId(SsdAshaRow row, String actor) {
		M_User1 user = userLookup.findById(row.getExistingUserId())
				.orElseThrow(() -> new SsdSyncException("User " + row.getExistingUserId() + " no longer exists"));
		if (Boolean.TRUE.equals(user.getDeleted())) {
			throw new SsdSyncException("User " + user.getUserName() + " is deleted");
		}
		// the user must still have the Employee ID seen when the row was classified
		// (blank for UPDATE_EMPLOYEE_ID, the old value for REPLACE_EMPLOYEE_ID)
		String current = trim(user.getEmployeeID());
		String expected = SsdAshaRow.ACTION_REPLACE_EMPLOYEE_ID.equals(row.getAction()) ? row.getExistingEmployeeId()
				: null;
		if (current != null && !current.equals(expected) && !current.equals(row.getMctsId())) {
			throw new SsdSyncException("User " + user.getUserName() + " now has Employee ID " + current);
		}
		if (!user.getUserName().equals(row.getExistingUserName())) {
			throw new SsdSyncException("User " + user.getUserID() + " now has username " + user.getUserName());
		}
		if (!userLookup.findActiveByEmployeeIds(List.of(row.getMctsId())).stream()
				.allMatch(u -> u.getUserID().equals(user.getUserID()))) {
			throw new SsdSyncException("Employee ID " + row.getMctsId() + " is already used by another user");
		}
		user.setEmployeeID(row.getMctsId());
		user.setModifiedBy(actor);
		return userLookup.save(user).getUserID();
	}

	private Integer createUser(SsdAshaRow row, SsdAsha ssd, Masters m, Integer serviceProviderID, String actor) {
		// re-check inside the transaction: another sync may have created it meanwhile
		if (!userLookup.findActiveByUserNames(List.of(row.getMctsId())).isEmpty()) {
			throw new SsdSyncException("Username " + row.getMctsId() + " already exists");
		}
		if (!userLookup.findActiveByEmployeeIds(List.of(row.getMctsId())).isEmpty()) {
			throw new SsdSyncException("Employee ID " + row.getMctsId() + " already exists");
		}
		requireContactFree(userLookup, row.getMobile());
		NameParts name = splitName(ssd.getAshaName(), m);

		M_User1 u = new M_User1();
		u.setTitleID(name.titleId);
		u.setFirstName(name.first);
		u.setMiddleName(name.middle);
		u.setLastName(name.last);
		u.setGenderID(m.genderId == null ? null : m.genderId.shortValue());
		u.setDesignationID(m.designationId);
		u.setDesignationName(m.designationName);
		u.setUserName(row.getMctsId());
		u.setContactNo(row.getMobile());
		u.setEmergencyContactNo(emergencyOr(ssd.getEmergencyContactNo(), row.getMobile()));
		u.setEmployeeID(row.getMctsId());
		u.setdOB(parseDate(ssd.getDob()));
		u.setdOJ(parseDate(ssd.getDoj()));
		u.setPassword(hashPassword(defaultPassword));
		u.setStatusID(2);
		u.setDeleted(false);
		u.setServiceProviderID(serviceProviderID);
		u.setCreatedBy(actor);
		u.setModifiedBy(actor);
		u.setRemarks(clip("Synced from SSD (sl_no " + ssd.getSlNo() + ", " + clean(ssd.getBphcName()) + " / "
				+ clean(ssd.getHealthFacility()) + " / " + clean(ssd.getHealthSubfacility()) + ")", 255));
		M_User1 saved = employeeMaster.saveBulkUserEmployee(u);

		M_UserDemographics demo = new M_UserDemographics();
		demo.setUserID(saved.getUserID());
		demo.setCountryID(91);
		String address = clean(ssd.getAddress());
		if (address == null || address.isEmpty()) {
			address = clean(ssd.getVillage());
		}
		String[] addr = splitAddress(address);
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

	List<SsdAshaRow> classify(List<SsdAsha> data) {
		List<SsdAshaRow> rows = new ArrayList<>();
		if (data == null || data.isEmpty()) {
			return rows;
		}
		// counts inside this batch, to flag duplicates
		Map<String, Integer> phoneCount = new HashMap<>();
		Map<String, Integer> idCount = new HashMap<>();
		for (SsdAsha a : data) {
			String ph = normalizePhone(a.getContactNo());
			String id = trim(a.getAshaMctsEmpId());
			if (ph != null) {
				phoneCount.merge(ph, 1, Integer::sum);
			}
			if (id != null) {
				idCount.merge(id, 1, Integer::sum);
			}
		}
		// username = Employee ID (MCTS id) for new users; older users may still have username = phone
		Map<String, M_User1> byUserName = new HashMap<>();
		Map<String, List<M_User1>> byEmpId = new HashMap<>();
		Map<String, M_User1> byContact = new HashMap<>();
		Set<String> names = new HashSet<>(phoneCount.keySet());
		names.addAll(idCount.keySet());
		if (!names.isEmpty()) {
			userLookup.findActiveByUserNames(names).forEach(u -> byUserName.put(u.getUserName(), u));
		}
		if (!phoneCount.isEmpty()) {
			userLookup.findActiveByContactNos(phoneCount.keySet()).forEach(u -> byContact.putIfAbsent(u.getContactNo(), u));
		}
		if (!idCount.isEmpty()) {
			userLookup.findActiveByEmployeeIds(idCount.keySet())
					.forEach(u -> byEmpId.computeIfAbsent(u.getEmployeeID().trim(), k -> new ArrayList<>()).add(u));
		}

		for (SsdAsha a : data) {
			SsdAshaRow r = baseRow(a);
			String phone = r.getMobile();
			String id = r.getMctsId();
			List<M_User1> withId = id == null ? List.of() : byEmpId.getOrDefault(id, List.of());
			M_User1 byId = withId.isEmpty() ? null : withId.get(0);
			M_User1 byIdName = id == null ? null : byUserName.get(id);
			M_User1 byPhone = phone == null ? null : byUserName.get(phone);
			M_User1 existing = byId != null ? byId : byIdName != null ? byIdName : byPhone;
			if (existing != null) {
				r.setInSystem(true);
				r.setExistingUserId(existing.getUserID());
				r.setExistingUserName(existing.getUserName());
				r.setExistingEmployeeId(trim(existing.getEmployeeID()));
				r.setExistingName(fullName(existing));
			}

			if (id == null) {
				not(r, SsdAshaRow.INVALID, "MCTS ID is missing in SSD");
			} else if (idCount.getOrDefault(id, 0) > 1) {
				not(r, SsdAshaRow.DUPLICATE_IN_SSD, "MCTS ID " + id + " appears more than once in SSD data");
			} else if (byId != null) {
				// Employee ID already in AMRIT: nothing to create
				not(r, SsdAshaRow.IN_SYSTEM, "Already in system (Employee ID " + id + ", username "
						+ byId.getUserName() + ")");
			} else if (byIdName != null) {
				// username = MCTS id but Employee ID blank / different
				if (trim(byIdName.getEmployeeID()) == null) {
					r.setMatchStatus(SsdAshaRow.UPDATE_EMPLOYEE_ID);
					r.setAction(SsdAshaRow.ACTION_UPDATE_EMPLOYEE_ID);
					r.setSyncable(true);
					r.setEmployeeIdUpdatable(true);
					r.setMessage("Username " + id + " has no Employee ID; sync will add " + id);
				} else {
					not(r, SsdAshaRow.EMPLOYEE_ID_MISMATCH, "Username " + id + " has Employee ID "
							+ byIdName.getEmployeeID().trim() + "; use Update Employee ID to change it to " + id);
					r.setEmployeeIdUpdatable(true);
				}
			} else if (byPhone != null) {
				// older user created with username = phone
				String emp = trim(byPhone.getEmployeeID());
				if (emp == null) {
					r.setMatchStatus(SsdAshaRow.UPDATE_EMPLOYEE_ID);
					r.setAction(SsdAshaRow.ACTION_UPDATE_EMPLOYEE_ID);
					r.setSyncable(true);
					r.setEmployeeIdUpdatable(true);
					r.setMessage("Username " + phone + " (older user, username = phone) has no Employee ID; sync will add " + id);
				} else {
					not(r, SsdAshaRow.EMPLOYEE_ID_MISMATCH, "Username " + phone + " has Employee ID " + emp
							+ ", SSD has " + id + "; use Update Employee ID to change it to " + id);
					r.setEmployeeIdUpdatable(true);
				}
			} else if (phone == null) {
				not(r, SsdAshaRow.INVALID, "Mobile number in SSD is missing or invalid (" + a.getContactNo()
						+ "); it is needed as the contact number");
			} else if (phoneCount.getOrDefault(phone, 0) > 1) {
				not(r, SsdAshaRow.DUPLICATE_IN_SSD, "Mobile " + phone
						+ " appears more than once in SSD data; contact number must be unique");
			} else if (byContact.containsKey(phone)) {
				M_User1 c = byContact.get(phone);
				r.setExistingUserId(c.getUserID());
				r.setExistingUserName(c.getUserName());
				r.setExistingEmployeeId(trim(c.getEmployeeID()));
				r.setExistingName(fullName(c));
				not(r, SsdAshaRow.CONTACT_IN_USE, "Mobile " + phone + " is already the contact number of username "
						+ c.getUserName() + "; contact number must be unique, not created");
			} else if (!isActive(a)) {
				not(r, SsdAshaRow.INACTIVE, "Inactive in SSD (" + statusText(a) + "); not created");
			} else {
				r.setMatchStatus(SsdAshaRow.NEW);
				r.setAction(SsdAshaRow.ACTION_CREATE);
				r.setSyncable(true);
				r.setMessage("Not in system; sync will create username " + id + " (contact " + phone + ")");
			}
			rows.add(r);
		}
		return rows;
	}

	/** Emergency number from SSD when it is a valid mobile, else the contact number. */
	static String emergencyOr(String ssdEmergency, String phone) {
		String e = normalizePhone(ssdEmergency);
		return e != null ? e : phone;
	}

	/** Contact numbers must be unique: refuse when another active user has it as contact or username. */
	static void requireContactFree(SsdUserLookupRepo lookup, String phone) {
		if (phone == null) {
			throw new SsdSyncException("Mobile number is missing; it is needed as the contact number");
		}
		M_User1 c = lookup.findActiveByContactNos(List.of(phone)).stream().findFirst()
				.orElse(lookup.findActiveByUserNames(List.of(phone)).stream().findFirst().orElse(null));
		if (c != null) {
			throw new SsdSyncException("Contact number " + phone + " is already used by username " + c.getUserName());
		}
	}

	/**
	 * replaceEmployeeId request: only rows of already registered users whose Employee ID is
	 * blank or different (and free) are changed; everything else is skipped.
	 */
	private static void markForReplace(SsdAshaRow row) {
		if (row.isEmployeeIdUpdatable()) {
			// blank Employee ID → fill it; different Employee ID → replace it
			row.setAction(row.getExistingEmployeeId() == null ? SsdAshaRow.ACTION_UPDATE_EMPLOYEE_ID
					: SsdAshaRow.ACTION_REPLACE_EMPLOYEE_ID);
			row.setSyncable(true);
		} else {
			row.setSyncable(false);
			if (SsdAshaRow.EMPLOYEE_ID_MISMATCH.equals(row.getMatchStatus())) {
				return;
			}
			row.setMessage("Employee ID not updated: status is " + row.getMatchStatus() + ". " + row.getMessage());
		}
	}

	private static void not(SsdAshaRow r, String status, String message) {
		r.setMatchStatus(status);
		r.setAction(SsdAshaRow.ACTION_NONE);
		r.setSyncable(false);
		r.setMessage(message);
	}

	private static SsdAshaRow baseRow(SsdAsha a) {
		SsdAshaRow r = new SsdAshaRow();
		r.setSlNo(a.getSlNo());
		r.setMctsId(trim(a.getAshaMctsEmpId()));
		r.setAshaName(clean(a.getAshaName()));
		r.setMobile(normalizePhone(a.getContactNo()));
		r.setDistrictName(clean(a.getDistrictName()));
		r.setBphcName(clean(a.getBphcName()));
		r.setHealthFacility(clean(a.getHealthFacility()));
		r.setHealthSubfacility(clean(a.getHealthSubfacility()));
		r.setVillage(clean(a.getVillage()));
		r.setSsdAshaStatus(a.getAshaStatus());
		r.setSsdCurrentStatus(clean(a.getAshaCurrentStatus()));
		r.setDob(a.getDob());
		r.setDoj(a.getDoj());
		return r;
	}

	private static SsdAsha findSsd(List<SsdAsha> data, SsdAshaRow row) {
		for (SsdAsha a : data) {
			if (row.getSlNo() != null ? row.getSlNo().equals(a.getSlNo())
					: row.getMctsId() != null && row.getMctsId().equals(trim(a.getAshaMctsEmpId()))) {
				return a;
			}
		}
		return null;
	}

	/** Active = asha_status 1 and not marked inactive / resign / death. */
	static boolean isActive(SsdAsha a) {
		if (a.getAshaStatus() == null || a.getAshaStatus() != 1) {
			return false;
		}
		String s = a.getAshaCurrentStatus() == null ? "" : a.getAshaCurrentStatus().trim().toLowerCase(Locale.ROOT);
		return !(s.equals("inactive") || s.equals("resign") || s.equals("resigned") || s.equals("death")
				|| s.equals("dead"));
	}

	private static String statusText(SsdAsha a) {
		String s = clean(a.getAshaCurrentStatus());
		return "asha_status " + a.getAshaStatus() + (s == null || s.isEmpty() ? "" : ", " + s);
	}

	/* ================================================================== */
	/* Masters and helpers */
	/* ================================================================== */

	private static final class Masters {
		Integer designationId;
		String designationName;
		Integer genderId;
		Integer stateId;
		Map<String, Integer> districts = new HashMap<>();
		Map<String, Integer> titles = new HashMap<>();

		Integer districtId(String name) {
			return name == null ? null : districts.get(name.toLowerCase(Locale.ROOT));
		}
	}

	private static final class NameParts {
		Integer titleId;
		String first;
		String middle;
		String last;
	}

	private Masters loadMasters() {
		Masters m = new Masters();
		List<M_Designation> des = designationRepo.findByDesignationName(designationName);
		if (des == null || des.isEmpty()) {
			throw new SsdSyncException("Designation '" + designationName + "' is not in m_designation");
		}
		m.designationId = des.get(0).getDesignationID();
		m.designationName = des.get(0).getDesignationName();
		for (M_Gender g : employeeMaster.getAllGender()) {
			if (g.getGenderName() != null && g.getGenderName().equalsIgnoreCase(genderName)) {
				m.genderId = g.getGenderID();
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

	/** "Mrs. Champa Saharia" → title Mrs, first Champa, last Saharia. */
	private static NameParts splitName(String raw, Masters m) {
		NameParts n = new NameParts();
		String s = clean(raw);
		if (s == null || s.isEmpty()) {
			n.first = "ASHA";
			return n;
		}
		String[] parts = s.split(" ");
		int start = 0;
		String maybeTitle = parts[0].replace(".", "").toLowerCase(Locale.ROOT);
		if (parts.length > 1 && m.titles.containsKey(maybeTitle)) {
			n.titleId = m.titles.get(maybeTitle);
			start = 1;
		} else if (m.titles.containsKey("mrs")) {
			n.titleId = m.titles.get("mrs");
		}
		List<String> rest = new ArrayList<>();
		for (int i = start; i < parts.length; i++) {
			String p = parts[i].replaceAll("\\.+$", "");
			if (!p.isEmpty()) {
				rest.add(p);
			}
		}
		if (rest.isEmpty()) {
			n.first = parts[0];
			return n;
		}
		n.first = clip(rest.get(0), 50);
		if (rest.size() > 1) {
			n.last = clip(rest.get(rest.size() - 1), 50);
		}
		if (rest.size() > 2) {
			n.middle = clip(String.join(" ", rest.subList(1, rest.size() - 1)), 50);
		}
		return n;
	}

	/** Address line columns hold 50 characters (as in Employee Master). */
	static final int ADDRESS_LINE_MAX = 50;

	/**
	 * Splits an address into line 1 and line 2 of at most 50 characters each, cutting at
	 * a space or comma where possible; anything beyond line 2 is dropped.
	 */
	static String[] splitAddress(String address) {
		String a = clean(address);
		if (a == null || a.isEmpty()) {
			return new String[] { null, null };
		}
		if (a.length() <= ADDRESS_LINE_MAX) {
			return new String[] { a, null };
		}
		int cut = Math.max(a.lastIndexOf(' ', ADDRESS_LINE_MAX), a.lastIndexOf(',', ADDRESS_LINE_MAX - 1) + 1);
		if (cut < 20) {
			cut = ADDRESS_LINE_MAX;
		}
		String first = a.substring(0, cut).replaceAll("[,\\s]+$", "");
		String rest = a.substring(cut).replaceAll("^[,\\s]+", "");
		if (rest.length() > ADDRESS_LINE_MAX) {
			int c2 = rest.lastIndexOf(' ', ADDRESS_LINE_MAX);
			rest = rest.substring(0, c2 < 20 ? ADDRESS_LINE_MAX : c2).trim();
		}
		return new String[] { first, rest.isEmpty() ? null : rest };
	}

	/** Keeps the 10-digit Indian mobile; strips spaces, +91 / 91 / 0 prefixes. Null if invalid. */
	static String normalizePhone(String raw) {
		if (raw == null) {
			return null;
		}
		// "9707483138/9435012345": the first valid number
		String[] parts = raw.split("[/,;|]");
		if (parts.length > 1) {
			for (String p : parts) {
				String n = normalizePhone(p);
				if (n != null) {
					return n;
				}
			}
			return null;
		}
		String digits = raw.replaceAll("[^0-9]", "");
		if (digits.length() == 12 && digits.startsWith("91")) {
			digits = digits.substring(2);
		} else if (digits.length() == 11 && digits.startsWith("0")) {
			digits = digits.substring(1);
		}
		return digits.matches("^[6-9]\\d{9}$") ? digits : null;
	}

	private static Date parseDate(String s) {
		if (s == null || s.isBlank()) {
			return null;
		}
		try {
			LocalDate d = LocalDate.parse(s.trim().substring(0, Math.min(10, s.trim().length())));
			return d.getYear() < 1900 || d.isAfter(LocalDate.now()) ? null : Date.valueOf(d);
		} catch (Exception e) {
			return null;
		}
	}

	private static String trim(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}

	/** Collapses tabs, new lines and repeated spaces. */
	static String clean(String s) {
		return s == null ? null : s.replaceAll("\\s+", " ").trim();
	}

	private static String clip(String s, int max) {
		return s == null || s.length() <= max ? s : s.substring(0, max);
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

	private static int requireDistrict(Integer distId) {
		if (distId == null || distId < 1) {
			throw new SsdSyncException("SSD district id (distId) is required");
		}
		return distId;
	}

	private static JsonObject pageInfo(SsdAshaPage ssd, int distId, int page, int limit) {
		JsonObject o = new JsonObject();
		o.addProperty("distId", distId);
		o.addProperty("districtName", ssd == null ? null : ssd.getDistrictName());
		o.addProperty("districtTotalCount", ssd == null ? null : ssd.getDistrictTotalCount());
		o.addProperty("page", page);
		o.addProperty("limit", limit);
		o.addProperty("totalPages", ssd == null ? null : ssd.getTotalPages());
		o.addProperty("count", ssd == null ? null : ssd.getCount());
		return o;
	}

	private static JsonObject summary(List<SsdAshaRow> rows) {
		Map<String, Integer> c = new LinkedHashMap<>();
		for (String s : new String[] { SsdAshaRow.IN_SYSTEM, SsdAshaRow.UPDATE_EMPLOYEE_ID, SsdAshaRow.NEW,
				SsdAshaRow.NEED_PHONE_UPDATE, SsdAshaRow.EMPLOYEE_ID_MISMATCH, SsdAshaRow.CONTACT_IN_USE,
				SsdAshaRow.INACTIVE, SsdAshaRow.INVALID, SsdAshaRow.DUPLICATE_IN_SSD }) {
			c.put(s, 0);
		}
		int inSystem = 0;
		int syncable = 0;
		int employeeIdUpdatable = 0;
		for (SsdAshaRow r : rows) {
			if (r.getMatchStatus() != null) {
				c.merge(r.getMatchStatus(), 1, Integer::sum);
			}
			inSystem += r.isInSystem() ? 1 : 0;
			syncable += r.isSyncable() ? 1 : 0;
			employeeIdUpdatable += r.isEmployeeIdUpdatable() ? 1 : 0;
		}
		JsonObject o = new JsonObject();
		o.addProperty("total", rows.size());
		o.addProperty("inSystem", inSystem);
		o.addProperty("notInSystem", rows.size() - inSystem);
		o.addProperty("syncable", syncable);
		o.addProperty("employeeIdUpdatable", employeeIdUpdatable);
		c.forEach(o::addProperty);
		return o;
	}

	/** Same PBKDF2WithHmacSHA512 format as Bulk Upload: iterations:saltHex:hashHex. */
	private static String hashPassword(String password) {
		try {
			int iterations = 1001;
			byte[] salt = new byte[16];
			SecureRandom.getInstance("SHA1PRNG").nextBytes(salt);
			PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 512);
			byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).getEncoded();
			return iterations + ":" + toHex(salt) + ":" + toHex(hash);
		} catch (Exception e) {
			throw new IllegalStateException("Unable to hash password", e);
		}
	}

	private static String toHex(byte[] array) {
		String hex = new BigInteger(1, array).toString(16);
		int padding = array.length * 2 - hex.length();
		return padding > 0 ? "0".repeat(padding) + hex : hex;
	}
}
