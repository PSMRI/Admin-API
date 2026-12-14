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
package com.iemr.admin.aspectj.inventoryaudit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.iemr.admin.service.indent.IndentUserResolver;
import com.iemr.admin.service.inventoryaudit.InventoryAuditService;
import com.iemr.admin.service.inventoryaudit.InventoryAuditService.Entry;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.mapper.OutputMapper;

import jakarta.servlet.http.HttpServletRequest;

/**
 * S9.3: audit trail of master and mapping changes made through the Admin API: service line and
 * role (and work location) mappings, store and store mappings, item to store mappings, Item
 * Master edits and bulk uploads (the uploaded file is kept). Old value = rows before the call,
 * new value = rows after it (or the request when the IDs are not known yet). Stock transactions
 * are audited by the stock services themselves.
 */
@Aspect
@Component
public class InventoryAuditAspect {

	private static final Logger LOG = LoggerFactory.getLogger(InventoryAuditAspect.class);

	/** How one endpoint is audited. */
	private static final class Spec {
		final String path;
		final boolean prefix;
		final String entity;
		final String action;
		final String table;
		final String pk;
		final String[] keys;
		final boolean pathId;
		final boolean file;

		Spec(String path, boolean prefix, String entity, String action, String table, String pk, String[] keys,
				boolean pathId, boolean file) {
			this.path = path;
			this.prefix = prefix;
			this.entity = entity;
			this.action = action;
			this.table = table;
			this.pk = pk;
			this.keys = keys;
			this.pathId = pathId;
			this.file = file;
		}
	}

	private static final String USR = "m_UserServiceRoleMapping";
	private static final String[] USR_KEYS = { "uSRMappingID", "USRMappingID", "usrMappingID", "usrMappingId" };
	private static final String[] FAC_KEYS = { "facilityID", "facilityId", "FacilityID" };
	private static final String[] IFM_KEYS = { "itemFacilityMapID", "ItemFacilityMapID" };
	private static final String[] ITEM_KEYS = { "itemID", "itemId", "ItemID" };

	private static final List<Spec> SPECS = List.of(
			// service line and role mapping (includes the work location of the mapping)
			new Spec("/userRoleMapping", false, "USER_ROLE_MAPPING", "CREATE", null, null, null, false, false),
			new Spec("/updateUserRoleMapping", false, "USER_ROLE_MAPPING", "UPDATE", USR, "USRMappingID", USR_KEYS, false, false),
			new Spec("/deleteUserRoleMapping", false, "USER_ROLE_MAPPING", "DELETE", USR, "USRMappingID", USR_KEYS, false, false),
			new Spec("/m/updateEmployeeRole", false, "USER_ROLE_MAPPING", "UPDATE", USR, "USRMappingID", USR_KEYS, false, false),
			new Spec("/m/deleteEmployeeRole", false, "USER_ROLE_MAPPING", "DELETE", USR, "USRMappingID", USR_KEYS, false, false),
			new Spec("/mappingProviderAdmintoProvider", false, "PROVIDER_ADMIN_MAPPING", "CREATE", null, null, null, false, false),
			new Spec("/editmappingProviderAdmintoProvider", false, "PROVIDER_ADMIN_MAPPING", "UPDATE", USR, "USRMappingID", USR_KEYS, false, false),
			new Spec("/deletemappingProviderAdmintoProvider", false, "PROVIDER_ADMIN_MAPPING", "DELETE", USR, "USRMappingID", USR_KEYS, false, false),
			// stores and store mappings
			new Spec("/createStore", false, "STORE", "CREATE", null, null, null, false, false),
			new Spec("/editStore", false, "STORE", "UPDATE", "m_facility", "FacilityID", FAC_KEYS, false, false),
			new Spec("/deleteStore", false, "STORE", "DELETE", "m_facility", "FacilityID", FAC_KEYS, false, false),
			new Spec("/createFacilityWithHierarchy", false, "STORE", "CREATE", null, null, null, false, false),
			new Spec("/updateFacilityWithHierarchy", false, "STORE", "UPDATE", "m_facility", "FacilityID", FAC_KEYS, false, false),
			new Spec("/deleteFacilityWithHierarchy", false, "STORE", "DELETE", "m_facility", "FacilityID", FAC_KEYS, false, false),
			new Spec("/mapStore", false, "STORE_MAPPING", "CREATE", null, null, null, false, false),
			new Spec("/deleteMapStore", false, "STORE_MAPPING", "DELETE", null, null, null, false, false),
			new Spec("/mapItemtoStrore", false, "ITEM_STORE_MAPPING", "CREATE", null, null, null, false, false),
			new Spec("/editItemtoStrore", false, "ITEM_STORE_MAPPING", "UPDATE", "m_itemfacilitymapping", "ItemFacilityMapID", IFM_KEYS, false, false),
			new Spec("/updateItemStoreThreshold", false, "ITEM_STORE_MAPPING", "UPDATE", "m_itemfacilitymapping", "ItemFacilityMapID", IFM_KEYS, false, false),
			new Spec("/deleteItemtoStrore", false, "ITEM_STORE_MAPPING", "DELETE", "m_itemfacilitymapping", "ItemFacilityMapID", IFM_KEYS, false, false),
			new Spec("/deleteItemStoreMapping", false, "ITEM_STORE_MAPPING", "DELETE", "m_itemfacilitymapping", "ItemFacilityMapID", IFM_KEYS, false, false),
			new Spec("/itemStoreMapping/save", false, "ITEM_STORE_MAPPING", "SAVE", null, null, null, false, false),
			// Item Master
			new Spec("/createItemMaster", false, "ITEM_MASTER", "CREATE", null, null, null, false, false),
			new Spec("/editItemMaster", false, "ITEM_MASTER", "UPDATE", "m_item", "ItemID", ITEM_KEYS, false, false),
			new Spec("/blockItemMaster/", true, "ITEM_MASTER", "BLOCK", "m_item", "ItemID", null, true, false),
			new Spec("/discontinueItemMaster/", true, "ITEM_MASTER", "DISCONTINUE", "m_item", "ItemID", null, true, false),
			// bulk uploads, with the file
			new Spec("/bulkRegistration", false, "USER_BULK_UPLOAD", "UPLOAD", null, null, null, false, true));

	private final InventoryAuditService audit;
	private final IndentUserResolver userResolver;
	private final StockSupport support;

	public InventoryAuditAspect(InventoryAuditService audit, IndentUserResolver userResolver, StockSupport support) {
		this.audit = audit;
		this.userResolver = userResolver;
		this.support = support;
	}

	@Around("within(com.iemr.admin.controller..*) && (@annotation(org.springframework.web.bind.annotation.PostMapping) "
			+ "|| @annotation(org.springframework.web.bind.annotation.RequestMapping))")
	public Object around(ProceedingJoinPoint pjp) throws Throwable {
		HttpServletRequest request = currentRequest();
		Spec spec = request == null ? null : match(request.getRequestURI());
		if (spec == null) {
			return pjp.proceed();
		}
		Object[] args = pjp.getArgs();
		JsonElement body = body(args);
		List<Integer> ids = new ArrayList<>();
		List<Map<String, Object>> before = null;
		try {
			ids = spec.pathId ? pathId(args) : spec.keys == null ? ids : InventoryAuditService.ids(body, spec.keys);
			if (spec.table != null && !ids.isEmpty()) {
				before = audit.snapshot(spec.table, spec.pk, ids);
			}
		} catch (RuntimeException e) {
			LOG.warn("Audit snapshot before " + spec.path + " failed: " + e.getMessage());
		}
		Object result = pjp.proceed();
		try {
			write(request, spec, args, body, ids, before, result);
		} catch (RuntimeException e) {
			LOG.error("Audit of " + spec.path + " failed: " + e.getMessage(), e);
		}
		return result;
	}

	private void write(HttpServletRequest request, Spec spec, Object[] args, JsonElement body, List<Integer> ids,
			List<Map<String, Object>> before, Object result) {
		if (!succeeded(result)) {
			return;
		}
		Entry e = new Entry();
		e.entityType = spec.entity;
		e.action = spec.action;
		e.entityId = ids.size() == 1 ? ids.get(0) : null;
		e.source = request.getMethod() + " " + request.getRequestURI();
		try {
			e.userId = userResolver.userId(request);
			e.userName = support.userName(e.userId);
		} catch (RuntimeException ex) {
			e.userName = request.getParameter("userName");
		}
		String requestJson = body == null ? null : InventoryAuditService.clean(body.toString());
		List<Map<String, Object>> after = spec.table != null && !ids.isEmpty() ? audit.snapshot(spec.table, spec.pk, ids)
				: null;
		e.oldValue = before == null ? null : InventoryAuditService.toJson(before);
		if (spec.file) {
			int count = body != null && body.isJsonArray() ? body.getAsJsonArray().size() : 1;
			Integer added = null;
			Object payload = result instanceof org.springframework.http.ResponseEntity
					? ((org.springframework.http.ResponseEntity<?>) result).getBody() : null;
			if (payload instanceof Map) {
				Object total = ((Map<?, ?>) payload).get("totalUser");
				Object reg = ((Map<?, ?>) payload).get("registeredUser");
				try {
					count = total == null ? count : Integer.parseInt(total.toString());
					added = reg == null ? null : Integer.valueOf(reg.toString());
				} catch (NumberFormatException ex) {
					// keep what we have
				}
			}
			Map<String, Object> nv = new java.util.LinkedHashMap<>();
			nv.put("records", count);
			nv.put("added", added);
			nv.put("rejected", added == null ? null : Math.max(0, count - added));
			nv.put("result", payload instanceof Map ? ((Map<?, ?>) payload).get("error") : String.valueOf(result));
			e.newValue = InventoryAuditService.toJson(nv);
			e.fileName = spec.entity.toLowerCase() + ".json";
			e.fileContent = InventoryAuditService.bytes(requestJson);
		} else {
			e.newValue = after != null ? InventoryAuditService.toJson(after) : requestJson;
		}
		location(e, after != null && !after.isEmpty() ? after.get(0) : before != null && !before.isEmpty() ? before.get(0) : null,
				body);
		audit.write(e);
	}

	/** Location of the entry from the changed row (or the request): psm, state, district, block, store. */
	private static void location(Entry e, Map<String, Object> row, JsonElement body) {
		Map<String, Object> src = row;
		if (src == null && body != null) {
			JsonElement first = body.isJsonArray() && body.getAsJsonArray().size() > 0 ? body.getAsJsonArray().get(0) : body;
			if (first.isJsonObject()) {
				src = new java.util.HashMap<>();
				for (Map.Entry<String, JsonElement> k : first.getAsJsonObject().entrySet()) {
					if (k.getValue().isJsonPrimitive()) {
						src.put(k.getKey(), k.getValue().getAsString());
					}
				}
			}
		}
		if (src == null) {
			return;
		}
		e.providerServiceMapId = intOf(src, "providerServiceMapID");
		e.stateId = intOf(src, "stateID");
		e.districtId = intOf(src, "districtID");
		e.blockId = intOf(src, "blockID");
		e.facilityId = intOf(src, "facilityID");
		if (e.facilityId == null) {
			e.facilityId = intOf(src, "workingLocationID");
		}
	}

	private static Integer intOf(Map<String, Object> m, String key) {
		for (Map.Entry<String, Object> k : m.entrySet()) {
			if (k.getKey().equalsIgnoreCase(key) && k.getValue() != null) {
				try {
					return Integer.valueOf(k.getValue().toString().trim());
				} catch (NumberFormatException ex) {
					return null;
				}
			}
		}
		return null;
	}

	/** Our responses are an OutputResponse (statusCode in the body) or a ResponseEntity of a map. */
	private static boolean succeeded(Object result) {
		if (result == null) {
			return false;
		}
		Object payload = result instanceof org.springframework.http.ResponseEntity
				? ((org.springframework.http.ResponseEntity<?>) result).getBody() : result;
		if (payload instanceof Map) {
			Object code = ((Map<?, ?>) payload).get("statusCode");
			return code == null || "200".equals(code.toString());
		}
		try {
			JsonElement j = JsonParser.parseString(payload.toString());
			if (j.isJsonObject() && j.getAsJsonObject().has("statusCode")) {
				return j.getAsJsonObject().get("statusCode").getAsInt() == 200;
			}
		} catch (RuntimeException ex) {
			// not JSON: treat as done
		}
		return true;
	}

	private static Spec match(String uri) {
		if (uri == null) {
			return null;
		}
		for (Spec s : SPECS) {
			if (s.prefix ? uri.contains(s.path) : uri.endsWith(s.path)) {
				return s;
			}
		}
		return null;
	}

	private static List<Integer> pathId(Object[] args) {
		List<Integer> out = new ArrayList<>();
		for (Object a : args) {
			if (a instanceof Integer) {
				out.add((Integer) a);
				break;
			}
		}
		return out;
	}

	/** The request body: a String argument, else the first model / list argument as JSON. */
	private static JsonElement body(Object[] args) {
		for (Object a : args) {
			if (a instanceof String) {
				try {
					return JsonParser.parseString((String) a);
				} catch (RuntimeException e) {
					// not JSON (e.g. a userName request param): try the next one
				}
			}
		}
		for (Object a : args) {
			if (a == null || a instanceof String || a instanceof Number || a instanceof Boolean
					|| a instanceof HttpServletRequest || a.getClass().getName().startsWith("jakarta.servlet")
					|| a.getClass().getName().startsWith("org.springframework")) {
				continue;
			}
			try {
				return OutputMapper.gsonWithoutExpose().toJsonTree(a);
			} catch (RuntimeException e) {
				return null;
			}
		}
		return null;
	}

	private static HttpServletRequest currentRequest() {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes) {
			return ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
		}
		return null;
	}
}
