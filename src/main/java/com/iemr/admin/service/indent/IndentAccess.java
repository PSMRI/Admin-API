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
package com.iemr.admin.service.indent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.iemr.admin.repo.indent.IndentLookupDao;
import com.iemr.admin.service.provideronboard.AdminIndentHierarchyService;

import jakarta.annotation.PostConstruct;

/**
 * Who is the caller, which store do they act for, and what may they do.
 *
 * <p>Role and store come from m_UserServiceRoleMapping for the Inventory service
 * line. A store match alone is never enough: admins and viewers can be mapped
 * to the same store.</p>
 *
 * <p>Roles are recognised by m_role.RoleID when {@code inventory.indent.*-role-ids} are
 * configured (recommended), otherwise by the exact role name (case-insensitive) in
 * {@code inventory.indent.*-roles}. No pattern matching: renaming a role, or a test role
 * that merely contains "Store Manager", does not grant anything.</p>
 *
 * <ul>
 * <li>Requester (save, submit, deleteDraft, cancel, raised): Block / TU Store User,
 * District / State Store Manager, and the store must have a parent store.</li>
 * <li>Approver (forApproval, action, pendingAlerts, alertCount, forTransfer, transfer
 * against an indent): District / State / National Store Manager.</li>
 * <li>Register and export: any mapped role; own store and below; top store and global roles: all.</li>
 * </ul>
 */
@Component
public class IndentAccess {

	private static final Logger LOG = LoggerFactory.getLogger(IndentAccess.class);

	/** m_role.RoleID lists (comma separated). When set, they replace the name lists. */
	@Value("${inventory.indent.requester-role-ids:}")
	private String requesterRoleIds;

	@Value("${inventory.indent.approver-role-ids:}")
	private String approverRoleIds;

	@Value("${inventory.indent.price-role-ids:}")
	private String priceRoleIds;

	@Value("${inventory.indent.global-role-ids:}")
	private String globalRoleIds;

	/** Exact m_role.RoleName lists (comma separated, case-insensitive); used when no IDs are set. */
	@Value("${inventory.indent.requester-roles:Block / TU Store User,District Store Manager,State Store Manager}")
	private String requesterRoleNames;

	@Value("${inventory.indent.approver-roles:District Store Manager,State Store Manager,National Store Manager}")
	private String approverRoleNames;

	@Value("${inventory.indent.price-roles:National Store Manager,National Admin,Super Admin,Inventory Super Admin}")
	private String priceRoleNames;

	@Value("${inventory.indent.global-roles:Super Admin,Inventory Super Admin,National Admin}")
	private String globalRoleNames;

	/**
	 * User names of the Super Admin login (Common-API superUserAuthenticate). That user has no
	 * role mapping, so it is matched by m_user.UserName and treated as the Super Admin role.
	 */
	@Value("${inventory.indent.super-admin-usernames:SuperAdmin}")
	private String superAdminUserNames;

	/** m_servicemaster.ServiceName of the Inventory service line (case-insensitive); empty = no filter. */
	@Value("${inventory.indent.service-line:Inventory}")
	private String serviceLine;

	/**
	 * Service lines (m_servicemaster.ServiceName) whose Item Master the indent item pickers use,
	 * in order of preference; the first one of the store's state that has items wins.
	 */
	@Value("${inventory.indent.item-service-lines:Inventory}")
	private String itemServiceLines;

	public List<String> getItemServiceLines() {
		List<String> out = new ArrayList<>();
		for (String s : (itemServiceLines == null ? "" : itemServiceLines).split(",")) {
			if (!s.isBlank()) {
				out.add(s.trim());
			}
		}
		return out;
	}

	private RoleSet requesterRoles;
	private RoleSet approverRoles;
	private RoleSet priceRoles;
	private RoleSet globalRoles;

	private final IndentLookupDao lookup;
	private final AdminIndentHierarchyService hierarchy;

	public IndentAccess(IndentLookupDao lookup, AdminIndentHierarchyService hierarchy) {
		this.lookup = lookup;
		this.hierarchy = hierarchy;
	}

	/**
	 * Store of an admin who raises an indent from the admin screens: fromFacilityId must be
	 * one of the user's stores in GET /indent/adminHierarchy, toUserID one of its
	 * raiseIndentTo admins and toFacilityId one of their stores (default: ParentFacilityID
	 * of the From store, else the only store of the admin(s) above). The returned context's
	 * parentFacilityId is the To store. Flags by level: Block raises; District / State
	 * raise and approve; National approves, sees prices and is a global viewer.
	 */
	@SuppressWarnings("unchecked")
	public StoreContext resolveHierarchyStore(Integer userId, Integer serviceId, Integer fromFacilityId,
			Integer toFacilityId, Integer toUserId) {
		Map<String, Object> h;
		try {
			h = hierarchy.getIndentHierarchy(userId, serviceId);
		} catch (IllegalArgumentException e) {
			throw IndentException.forbidden(e.getMessage());
		}
		List<Map<String, Object>> stores = (List<Map<String, Object>>) h.getOrDefault("stores", new ArrayList<>());
		if (stores.stream().noneMatch(s -> fromFacilityId.equals(s.get("facilityID")))) {
			throw IndentException.forbidden("Store " + fromFacilityId + " is not one of your stores");
		}
		Map<String, Object> raiseTo = (Map<String, Object>) h.get("raiseIndentTo");
		List<Map<String, Object>> admins = raiseTo == null ? new ArrayList<>()
				: (List<Map<String, Object>>) raiseTo.getOrDefault("admins", new ArrayList<>());
		if (toUserId != null) {
			admins = admins.stream().filter(a -> toUserId.equals(a.get("userID"))).collect(Collectors.toList());
			if (admins.isEmpty()) {
				throw IndentException.badRequest("toUserID " + toUserId + " is not an admin above you");
			}
		}
		Set<Integer> aboveStores = new LinkedHashSet<>();
		for (Map<String, Object> a : admins) {
			for (Map<String, Object> s : (List<Map<String, Object>>) a.getOrDefault("stores", new ArrayList<>())) {
				aboveStores.add((Integer) s.get("facilityID"));
			}
		}
		Object[] f = lookup.findFacility(fromFacilityId);
		if (f == null) {
			throw IndentException.badRequest("Store " + fromFacilityId + " is not active");
		}
		Integer to = toFacilityId;
		if (to != null) {
			if (!aboveStores.contains(to)) {
				throw IndentException.badRequest("toFacilityId " + to + " is not a store of the admin above you");
			}
		} else {
			Integer parent = IndentLookupDao.toInt(f[3]);
			to = parent != null ? parent : aboveStores.size() == 1 ? aboveStores.iterator().next() : null;
		}
		String type = (String) h.get("adminPermissionType");
		String level = adminLevel(type);
		StoreContext ctx = new StoreContext();
		ctx.userId = userId;
		List<Map<String, Object>> locations = (List<Map<String, Object>>) h.getOrDefault("locations", new ArrayList<>());
		ctx.usrMappingId = locations.isEmpty() ? null : (Integer) locations.get(0).get("uSRMappingID");
		ctx.facilityId = fromFacilityId;
		ctx.facilityName = (String) f[1];
		ctx.facilityCode = (String) f[2];
		ctx.parentFacilityId = to;
		ctx.providerServiceMapId = f[4] != null ? IndentLookupDao.toInt(f[4])
				: locations.isEmpty() ? null : (Integer) locations.get(0).get("providerServiceMapID");
		ctx.roleId = 11;
		ctx.roleName = type == null || type.isBlank() ? "National Admin" : type.trim();
		ctx.roles.add(ctx.roleName);
		ctx.storeManagerId = userId;
		ctx.storeManagerName = lookup.findUserFullName(userId);
		boolean national = "national".equals(level);
		ctx.requester = !national;
		ctx.approver = !"block".equals(level);
		ctx.canViewPrice = national || priceRoles.contains(ctx.roleId, ctx.roleName);
		ctx.globalViewer = national;
		return ctx;
	}

	/**
	 * Store IDs of the user in GET /indent/adminHierarchy (the stores an admin may raise
	 * indents from). Empty when the user has no admin hierarchy.
	 */
	@SuppressWarnings("unchecked")
	public Set<Integer> hierarchyStoreIds(Integer userId, Integer serviceId) {
		Set<Integer> out = new LinkedHashSet<>();
		try {
			Map<String, Object> h = hierarchy.getIndentHierarchy(userId, serviceId);
			for (Map<String, Object> s : (List<Map<String, Object>>) h.getOrDefault("stores", new ArrayList<>())) {
				Object id = s.get("facilityID");
				if (id instanceof Number) {
					out.add(((Number) id).intValue());
				}
			}
		} catch (RuntimeException e) {
			LOG.debug("No admin hierarchy stores for user " + userId + ": " + e.getMessage());
		}
		return out;
	}

	@PostConstruct
	void init() {
		requesterRoles = new RoleSet(requesterRoleIds, requesterRoleNames);
		approverRoles = new RoleSet(approverRoleIds, approverRoleNames);
		priceRoles = new RoleSet(priceRoleIds, priceRoleNames);
		globalRoles = new RoleSet(globalRoleIds, globalRoleNames);
		if (!requesterRoles.byId() || !approverRoles.byId()) {
			LOG.warn("Indent roles are matched by role NAME. Set inventory.indent.requester-role-ids and "
					+ "inventory.indent.approver-role-ids (m_role.RoleID) before go-live.");
		}
	}

	/** A role list given either as m_role IDs or as exact names. */
	public static final class RoleSet {
		private final Set<Integer> ids;
		private final Set<String> names;

		public RoleSet(String idsCsv, String namesCsv) {
			ids = Arrays.stream((idsCsv == null ? "" : idsCsv).split(",")).map(String::trim)
					.filter(x -> !x.isEmpty()).map(Integer::valueOf).collect(Collectors.toSet());
			names = Arrays.stream((namesCsv == null ? "" : namesCsv).split(",")).map(x -> norm(x))
					.filter(x -> !x.isEmpty()).collect(Collectors.toSet());
		}

		public boolean byId() {
			return !ids.isEmpty();
		}

		public boolean contains(Integer roleId, String roleName) {
			if (byId()) {
				return roleId != null && ids.contains(roleId);
			}
			return roleName != null && names.contains(norm(roleName));
		}

		private static String norm(String s) {
			return s == null ? "" : s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
		}
	}

	/** Caller acting for one store. */
	public static class StoreContext {
		public Integer userId;
		public Integer usrMappingId;
		public Integer facilityId;
		public String facilityName;
		public String facilityCode;
		public Integer parentFacilityId;
		public Integer providerServiceMapId;
		public Integer storeManagerId;
		public String storeManagerName;
		/** Primary role (the one that grants the most), for display. */
		public Integer roleId;
		public String roleName;
		public Set<String> roles = new LinkedHashSet<>();
		public boolean requester;
		public boolean approver;
		public boolean canViewPrice;
		public boolean globalViewer;

		public boolean canRaiseIndent() {
			return requester && parentFacilityId != null;
		}
	}

	/**
	 * Resolve the caller's store. With several stores mapped, usrMappingId picks
	 * one; with usrMappingId only that mapping's role counts.
	 */
	public StoreContext resolveStore(Integer userId, Integer usrMappingId) {
		if (userId == null) {
			throw new IndentException(IndentException.UNAUTHORIZED, "Unable to identify the logged-in user");
		}
		List<Object[]> rows = lookup.findUserStoreMappings(userId, usrMappingId, serviceLine);
		if (rows.isEmpty()) {
			// no Inventory store mapping: use the store of the Provider Admin mapping, if any
			List<StoreContext> admin = resolveAdminStores(userId, usrMappingId);
			if (admin.size() == 1) {
				return admin.get(0);
			}
			if (admin.size() > 1) {
				throw IndentException.badRequest("usrMappingId is required when the admin is mapped to more than "
						+ "one store, so that the store of that mapping is used");
			}
			throw IndentException.forbidden(usrMappingId == null
					? "No Inventory store is mapped to the logged-in user"
					: "usrMappingId " + usrMappingId + " is not an Inventory store mapping of the logged-in user");
		}
		if (rows.size() > 1) {
			throw IndentException.badRequest("usrMappingId is required when the user has more than one "
					+ "Inventory mapping, so that the role and store of that mapping are used");
		}
		StoreContext ctx = buildContext(userId, rows.get(0), lookup.findUserFullName(userId));
		if (ctx == null) {
			throw IndentException.badRequest("Store " + IndentLookupDao.toInt(rows.get(0)[1])
					+ " mapped to the user is not active");
		}
		return ctx;
	}

	/**
	 * Store of the user under one service line / state (providerServiceMapID chosen on the
	 * Stock screens: Serviceline -> State). Store mapping of that PSM first, else the admin
	 * store of a Provider Admin mapping of that PSM. One store is required.
	 */
	public StoreContext resolveStoreForPsm(Integer userId, Integer providerServiceMapId) {
		if (userId == null) {
			throw new IndentException(IndentException.UNAUTHORIZED, "Unable to identify the logged-in user");
		}
		String name = lookup.findUserFullName(userId);
		List<StoreContext> found = new ArrayList<>();
		Set<Integer> facilities = new LinkedHashSet<>();
		for (Object[] row : lookup.findUserStoreMappingsByPsm(userId, providerServiceMapId)) {
			StoreContext ctx = buildContext(userId, row, name);
			if (ctx != null && facilities.add(ctx.facilityId)) {
				found.add(ctx);
			}
		}
		if (found.isEmpty()) {
			for (Object[] r : lookup.findAdminStoreMappings(userId)) {
				if (providerServiceMapId.equals(IndentLookupDao.toInt(r[2]))) {
					for (StoreContext ctx : resolveAdminStores(userId, IndentLookupDao.toInt(r[0]))) {
						if (facilities.add(ctx.facilityId)) {
							ctx.providerServiceMapId = providerServiceMapId;
							found.add(ctx);
						}
					}
				}
			}
		}
		if (found.isEmpty()) {
			throw IndentException.forbidden("No store of this service line is mapped to the logged-in user "
					+ "(providerServiceMapID " + providerServiceMapId + ")");
		}
		if (found.size() > 1) {
			throw IndentException.badRequest("More than one store is mapped to you for this service line; send "
					+ "usrMappingID to choose one");
		}
		return found.get(0);
	}

	/**
	 * Every Inventory store mapping of the user (for the UI store switcher). Each
	 * entry carries that mapping's role and flags; mappings to inactive stores are skipped.
	 */
	public List<StoreContext> resolveAllStores(Integer userId) {
		if (userId == null) {
			throw new IndentException(IndentException.UNAUTHORIZED, "Unable to identify the logged-in user");
		}
		String name = lookup.findUserFullName(userId);
		List<StoreContext> out = new ArrayList<>();
		for (Object[] row : lookup.findUserStoreMappings(userId, null, serviceLine)) {
			StoreContext ctx = buildContext(userId, row, name);
			if (ctx != null) {
				out.add(ctx);
			}
		}
		// Provider Admin stores the user does not already have through an Inventory mapping
		for (StoreContext admin : resolveAdminStores(userId, null)) {
			if (out.stream().noneMatch(c -> c.facilityId.equals(admin.facilityId))) {
				out.add(admin);
			}
		}
		return out;
	}

	/**
	 * Stores of a Provider Admin (no FacilityID on the mapping): one context per store
	 * found at the admin's mapped locations (IndentLookupDao.findAdminStoreMappings).
	 * Flags by adminPermissionType: Block Admin raises indents; District / State Admin
	 * raise and approve / transfer; National Admin (or no type) approves / transfers,
	 * sees prices and is a global viewer. usrMappingId, when sent, must be one of the
	 * admin's mapping rows of that store.
	 */
	public List<StoreContext> resolveAdminStores(Integer userId, Integer usrMappingId) {
		Map<Integer, List<Object[]>> byFacility = new LinkedHashMap<>();
		Map<String, Integer> facilityOfLocation = new LinkedHashMap<>();
		for (Object[] r : lookup.findAdminStoreMappings(userId)) {
			String level = adminLevel((String) r[4]);
			String location = level + ":" + ("block".equals(level) ? r[7]
					: "district".equals(level) ? r[6] : "state".equals(level) ? r[5] : "");
			Integer facilityId = IndentLookupDao.toInt(r[1]);
			// several stores at one location: the first one is used (typed store of the level first,
			// then the lowest FacilityID; see findAdminStoreMappings)
			Integer chosen = facilityOfLocation.putIfAbsent(location, facilityId);
			if (chosen != null && !chosen.equals(facilityId)) {
				continue;
			}
			byFacility.computeIfAbsent(facilityId, k -> new ArrayList<>()).add(r);
		}
		String name = lookup.findUserFullName(userId);
		List<StoreContext> out = new ArrayList<>();
		for (Map.Entry<Integer, List<Object[]>> e : byFacility.entrySet()) {
			List<Object[]> rows = e.getValue();
			Object[] first = rows.get(0);
			if (usrMappingId != null
					&& rows.stream().noneMatch(r -> usrMappingId.equals(IndentLookupDao.toInt(r[0])))) {
				continue;
			}
			Object[] f = lookup.findFacility(e.getKey());
			if (f == null) {
				continue;
			}
			String level = adminLevel((String) first[4]);
			StoreContext ctx = new StoreContext();
			ctx.userId = userId;
			ctx.usrMappingId = usrMappingId != null ? usrMappingId : IndentLookupDao.toInt(first[0]);
			ctx.facilityId = e.getKey();
			ctx.facilityName = (String) f[1];
			ctx.facilityCode = (String) f[2];
			ctx.parentFacilityId = IndentLookupDao.toInt(f[3]);
			// the store's own (Inventory) service mapping, so item lists match the store
			ctx.providerServiceMapId = f[4] != null ? IndentLookupDao.toInt(f[4]) : IndentLookupDao.toInt(first[2]);
			ctx.roleId = IndentLookupDao.toInt(first[3]);
			ctx.roleName = first[4] == null || ((String) first[4]).isBlank() ? "National Admin" : ((String) first[4]).trim();
			ctx.roles.add(ctx.roleName);
			ctx.storeManagerId = userId;
			ctx.storeManagerName = name;
			boolean national = "national".equals(level);
			ctx.requester = !national;
			ctx.approver = !"block".equals(level);
			ctx.canViewPrice = national || priceRoles.contains(ctx.roleId, ctx.roleName);
			ctx.globalViewer = national;
			out.add(ctx);
		}
		return out;
	}

	/** block / district / state / national from adminPermissionType (null or unknown = national). */
	static String adminLevel(String adminPermissionType) {
		String p = adminPermissionType == null ? "" : adminPermissionType.toLowerCase(Locale.ROOT);
		if (p.contains("block")) {
			return "block";
		}
		if (p.contains("district")) {
			return "district";
		}
		if (p.contains("state")) {
			return "state";
		}
		return "national";
	}

	/** One mapping row -> context with role flags; null when the store is not active. */
	private StoreContext buildContext(Integer userId, Object[] row, String userFullName) {
		StoreContext ctx = new StoreContext();
		ctx.userId = userId;
		ctx.usrMappingId = IndentLookupDao.toInt(row[0]);
		ctx.facilityId = IndentLookupDao.toInt(row[1]);
		ctx.providerServiceMapId = IndentLookupDao.toInt(row[2]);
		ctx.roleId = IndentLookupDao.toInt(row[3]);
		ctx.roleName = row[4] == null ? null : ((String) row[4]).trim();
		if (ctx.roleName != null) {
			ctx.roles.add(ctx.roleName);
		}
		Object[] f = lookup.findFacility(ctx.facilityId);
		if (f == null) {
			return null;
		}
		ctx.facilityName = (String) f[1];
		ctx.facilityCode = (String) f[2];
		ctx.parentFacilityId = IndentLookupDao.toInt(f[3]);
		if (ctx.providerServiceMapId == null) {
			ctx.providerServiceMapId = IndentLookupDao.toInt(f[4]);
		}
		ctx.storeManagerId = userId;
		ctx.storeManagerName = userFullName;
		ctx.requester = requesterRoles.contains(ctx.roleId, ctx.roleName);
		ctx.approver = approverRoles.contains(ctx.roleId, ctx.roleName);
		ctx.canViewPrice = priceRoles.contains(ctx.roleId, ctx.roleName);
		ctx.globalViewer = globalRoles.contains(ctx.roleId, ctx.roleName);
		// a Provider Admin row (role 11) with a store set directly on the mapping: none of the store
		// roles match, so the flags come from the admin level, as for the admin's location store
		if (Integer.valueOf(PROVIDER_ADMIN_ROLE_ID).equals(ctx.roleId) && !ctx.requester && !ctx.approver
				&& !ctx.globalViewer) {
			String type = lookup.findAdminPermissionType(userId);
			String level = adminLevel(type);
			boolean national = "national".equals(level);
			ctx.roleName = type == null || type.isBlank() ? "National Admin" : type.trim();
			ctx.roles.add(ctx.roleName);
			ctx.requester = !national;
			ctx.approver = !"block".equals(level);
			ctx.canViewPrice = ctx.canViewPrice || national;
			ctx.globalViewer = national;
		}
		return ctx;
	}

	/** RoleID of Provider Admin - Provider Mapping rows. */
	private static final int PROVIDER_ADMIN_ROLE_ID = 11;

	/**
	 * Like {@link #resolveStore} but also accepts users with a global role and no
	 * store mapping (e.g. Super Admin): they get a context with facilityId = null.
	 */
	public StoreContext resolveViewer(Integer userId, Integer usrMappingId) {
		try {
			return resolveStore(userId, usrMappingId);
		} catch (IndentException e) {
			if (e.getStatusCode() != IndentException.FORBIDDEN || usrMappingId != null) {
				throw e;
			}
			Object[] global = null;
			for (Object[] r : lookup.findUserRoles(userId)) {
				if (globalRoles.contains(IndentLookupDao.toInt(r[0]), (String) r[1])) {
					global = r;
					break;
				}
			}
			boolean superAdminLogin = global == null && isSuperAdminLogin(userId);
			if (global == null && !superAdminLogin) {
				throw e;
			}
			StoreContext ctx = new StoreContext();
			ctx.userId = userId;
			ctx.roleId = superAdminLogin ? null : IndentLookupDao.toInt(global[0]);
			ctx.roleName = superAdminLogin ? "Super Admin" : (String) global[1];
			ctx.roles.add(ctx.roleName);
			ctx.globalViewer = true;
			ctx.canViewPrice = superAdminLogin || priceRoles.contains(ctx.roleId, ctx.roleName);
			ctx.storeManagerName = lookup.findUserFullName(userId);
			return ctx;
		}
	}

	/** True when the user is the Super Admin login (m_user.UserName in inventory.indent.super-admin-usernames). */
	private boolean isSuperAdminLogin(Integer userId) {
		String name = lookup.findUserName(userId);
		if (name == null || superAdminUserNames == null) {
			return false;
		}
		for (String s : superAdminUserNames.split(",")) {
			if (!s.isBlank() && s.trim().equalsIgnoreCase(name.trim())) {
				return true;
			}
		}
		return false;
	}

	/** 403 unless the caller may raise / submit / delete / cancel indents for their store. */
	public void requireRequester(StoreContext ctx, String what) {
		if (!ctx.requester) {
			throw IndentException.forbidden("Your role (" + roleText(ctx) + ") cannot " + what
					+ ". Only a Block / TU Store User, a District / State Store Manager or a Block / District / "
					+ "State Admin can.");
		}
		if (ctx.parentFacilityId == null) {
			throw IndentException.forbidden(ctx.facilityName + " has no store above it, so it cannot " + what + ".");
		}
	}

	/** 403 unless the caller is a Store Manager who may approve / transfer for their store. */
	public void requireApprover(StoreContext ctx, String what) {
		if (!ctx.approver) {
			throw IndentException.forbidden("Your role (" + roleText(ctx) + ") cannot " + what
					+ ". Only a District, State or National Store Manager can.");
		}
	}

	/**
	 * Store IDs the caller may see in the register, or null for "all stores"
	 * (global role, or caller sits at the top-level store).
	 */
	/**
	 * The caller's admin-hierarchy stores (narrowed by serviceId, and to onlyStore when sent)
	 * plus every store under them (m_facility.ParentFacilityID tree).
	 */
	public Set<Integer> hierarchyScope(Integer userId, Integer serviceId, Integer onlyStore) {
		Set<Integer> roots = hierarchyStoreIds(userId, serviceId);
		if (onlyStore != null) {
			roots.retainAll(Set.of(onlyStore));
		}
		Set<Integer> out = new LinkedHashSet<>();
		for (Integer id : roots) {
			out.add(id);
			out.addAll(lookup.findSelfAndDescendantFacilityIds(id));
		}
		return out;
	}

	/** Result of {@link #registerScopeFor}: all = true means every store (global role / top store). */
	public static class Scope {
		public boolean all;
		public List<Integer> storeIds = new ArrayList<>();
		/** For the PDF title, e.g. "Darrang District Store and below". */
		public String label;
		/** The caller's own stores (mapping + adminHierarchy): their indents ignore the location filter. */
		public List<Integer> ownStores = new ArrayList<>();
	}

	/**
	 * Register scope (API 20 / 21): the Inventory mapping store and below (or all stores for a
	 * global role / top store) plus the admin-hierarchy stores and below, narrowed by serviceId.
	 * The register also shows indents raised to the caller (ToUserID), so a caller with no
	 * store gets an empty scope (only those indents) instead of 403.
	 */
	public Scope registerScopeFor(Integer userId, Integer usrMappingId, Integer serviceId) {
		Scope s = new Scope();
		Set<Integer> ids = new LinkedHashSet<>();
		IndentException mappingError = null;
		List<String> names = new ArrayList<>();
		try {
			StoreContext ctx = resolveViewer(userId, usrMappingId);
			List<Integer> mapped = registerScope(ctx);
			if (mapped == null) {
				s.all = true;
				s.label = ctx.facilityName == null ? "All stores" : ctx.facilityName + " (all stores)";
				return s;
			}
			ids.addAll(mapped);
			names.add(ctx.facilityName);
			s.ownStores.add(ctx.facilityId);
		} catch (IndentException e) {
			if (e.getStatusCode() != IndentException.FORBIDDEN) {
				throw e;
			}
			mappingError = e;
		}
		Set<Integer> roots = hierarchyStoreIds(userId, serviceId);
		s.ownStores.addAll(roots);
		ids.addAll(hierarchyScope(userId, serviceId, null));
		names.addAll(lookup.findFacilityNames(roots).values());
		names.removeIf(java.util.Objects::isNull);
		s.label = names.isEmpty() ? "Indents raised to you" : String.join(", ", names) + " and below";
		if (ids.isEmpty() && mappingError != null) {
			LOG.debug("Register: no store for user " + userId + " (" + mappingError.getMessage()
					+ "); showing indents raised to them only");
		}
		s.storeIds.addAll(ids);
		return s;
	}

	public List<Integer> registerScope(StoreContext ctx) {
		if (ctx.globalViewer || ctx.facilityId == null) {
			return null;
		}
		// only the National store (no parent AND no state) sees all stores; a Block / District
		// store whose parent is not set yet sees itself and below, not the whole country
		if (ctx.parentFacilityId == null && lookup.findFacilityStateId(ctx.facilityId) == null) {
			return null;
		}
		List<Integer> ids = lookup.findSelfAndDescendantFacilityIds(ctx.facilityId);
		return ids.isEmpty() ? new ArrayList<>(List.of(ctx.facilityId)) : ids;
	}

	/** Same approver rule as the indent APIs (used by the movement API for transfer and cancel). */
	public boolean isApprover(Integer roleId, String roleName) {
		return approverRoles.contains(roleId, roleName);
	}

	private static String roleText(StoreContext ctx) {
		return ctx.roles.isEmpty() ? "none" : String.join(", ", ctx.roles);
	}
}
