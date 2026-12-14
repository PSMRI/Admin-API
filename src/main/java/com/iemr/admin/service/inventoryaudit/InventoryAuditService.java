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
package com.iemr.admin.service.inventoryaudit;

import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;

/**
 * S9.3: audit trail. Writes who did what and when (old and new value, location) to
 * t_inventory_audit and lists it for Super Admin, Inventory Super Admin / National Admin (all
 * entries) and State Admin (Sub, own state). The table is append-only (V164 triggers refuse UPDATE and DELETE).
 */
@Service
public class InventoryAuditService {

	private static final Logger LOG = LoggerFactory.getLogger(InventoryAuditService.class);
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();
	/** Values never written to the audit log. */
	private static final Pattern SECRET = Pattern.compile("(?i).*(password|passwd|pwd|secret|token|otp).*");
	private static final int MAX_TEXT = 60000;

	private final NamedParameterJdbcTemplate jdbc;
	private final StockSupport support;

	@Value("${inventory.audit.viewer-roles:Super Admin,Inventory Super Admin,National Admin,State Admin}")
	private String viewerRoles;

	public InventoryAuditService(DataSource dataSource, StockSupport support) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
		this.support = support;
	}

	/** One audit entry. */
	public static class Entry {
		public String entityType;
		public Integer entityId;
		public String action;
		public String oldValue;
		public String newValue;
		public String userName;
		public Integer userId;
		public Integer providerServiceMapId;
		public Integer stateId;
		public Integer districtId;
		public Integer blockId;
		public Integer facilityId;
		public String source;
		public String fileName;
		public byte[] fileContent;
	}

	/** Writes the entry; an audit failure is logged and never breaks the action. */
	public void write(Entry e) {
		try {
			if (e.stateId == null && e.providerServiceMapId != null) {
				List<Integer> s = jdbc.queryForList("SELECT StateID FROM m_providerservicemapping WHERE ProviderServiceMapID = :p",
						new MapSqlParameterSource("p", e.providerServiceMapId), Integer.class);
				e.stateId = s.isEmpty() ? null : s.get(0);
			}
			MapSqlParameterSource p = new MapSqlParameterSource().addValue("t", e.entityType).addValue("i", e.entityId)
					.addValue("a", e.action).addValue("o", cut(e.oldValue)).addValue("n", cut(e.newValue))
					.addValue("u", e.userName == null ? "unknown" : e.userName);
			if (!support.auditHasLocation()) {
				jdbc.update("INSERT INTO t_inventory_audit (EntityType, EntityID, Action, OldValue, NewValue, CreatedBy) "
						+ "VALUES (:t, :i, :a, :o, :n, :u)", p);
				return;
			}
			p.addValue("uid", e.userId).addValue("p", e.providerServiceMapId).addValue("s", e.stateId)
					.addValue("d", e.districtId).addValue("b", e.blockId).addValue("f", e.facilityId)
					.addValue("src", e.source).addValue("fn", e.fileName).addValue("fc", e.fileContent);
			jdbc.update("INSERT INTO t_inventory_audit (EntityType, EntityID, Action, OldValue, NewValue, CreatedBy, UserID, "
					+ "ProviderServiceMapID, StateID, DistrictID, BlockID, FacilityID, Source, FileName, FileContent) "
					+ "VALUES (:t, :i, :a, :o, :n, :u, :uid, :p, :s, :d, :b, :f, :src, :fn, :fc)", p);
		} catch (RuntimeException ex) {
			LOG.error("Audit entry not written for " + e.entityType + " " + e.action + ": " + ex.getMessage(), ex);
		}
	}

	/** Rows of a table by primary key, secrets removed: the old / new value of a master change. */
	public List<Map<String, Object>> snapshot(String table, String pkColumn, Collection<Integer> ids) {
		if (ids == null || ids.isEmpty()) {
			return new ArrayList<>();
		}
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM " + table + " WHERE " + pkColumn + " IN (:ids)",
				new MapSqlParameterSource("ids", ids));
		List<Map<String, Object>> out = new ArrayList<>();
		for (Map<String, Object> r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			r.forEach((k, v) -> {
				if (!SECRET.matcher(k).matches() && !(v instanceof byte[])) {
					m.put(k, v instanceof java.util.Date ? v.toString() : v);
				}
			});
			out.add(m);
		}
		return out;
	}

	/** JSON text of a request body without secrets. */
	public static String clean(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			JsonElement e = JsonParser.parseString(json);
			strip(e);
			return GSON.toJson(e);
		} catch (RuntimeException ex) {
			return json.length() > 2000 ? json.substring(0, 2000) : json;
		}
	}

	private static void strip(JsonElement e) {
		if (e == null || e.isJsonNull()) {
			return;
		}
		if (e.isJsonArray()) {
			for (JsonElement c : e.getAsJsonArray()) {
				strip(c);
			}
		} else if (e.isJsonObject()) {
			JsonObject o = e.getAsJsonObject();
			for (String k : new ArrayList<>(o.keySet())) {
				if (SECRET.matcher(k).matches()) {
					o.remove(k);
				} else {
					strip(o.get(k));
				}
			}
		}
	}

	public static String toJson(Object o) {
		return o == null ? null : GSON.toJson(o);
	}

	public static byte[] bytes(String s) {
		return s == null ? null : s.getBytes(StandardCharsets.UTF_8);
	}

	private static String cut(String s) {
		return s == null || s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT) + "...(cut)";
	}

	/* ------------------------------ viewer ------------------------------ */

	/** Where the viewer may look: null = everywhere, else {level, id}. 403 for other roles. */
	public Object[] viewerScope(StockContext ctx) {
		String role = ctx.roleName == null ? "" : ctx.roleName.toLowerCase(Locale.ROOT);
		boolean allowed = false;
		for (String r : viewerRoles.split(",")) {
			if (!r.isBlank() && role.contains(r.trim().toLowerCase(Locale.ROOT))) {
				allowed = true;
				break;
			}
		}
		if (!allowed) {
			throw StockException.forbidden("Only Super Admin, Inventory Super Admin, National Admin or State Admin can view the audit log");
		}
		if (role.contains("super admin") && !role.contains("inventory") || ctx.isLevel(StockContext.NATIONAL)
				|| (ctx.globalViewer && ctx.stateId == null)) {
			return null;
		}
		if (ctx.isLevel(StockContext.DISTRICT) && ctx.districtId != null) {
			return new Object[] { "DistrictID", ctx.districtId };
		}
		if (ctx.isLevel(StockContext.BLOCK) && ctx.blockId != null) {
			return new Object[] { "BlockID", ctx.blockId };
		}
		if (ctx.stateId == null) {
			throw StockException.forbidden("Your mapping has no state, so the audit log cannot be limited to it");
		}
		return new Object[] { "StateID", ctx.stateId };
	}

	/** GET inventoryAudit/list: newest first, filtered and limited to the viewer's location. */
	public Map<String, Object> list(StockContext ctx, Map<String, String> f) {
		Object[] scope = viewerScope(ctx);
		boolean loc = support.auditHasLocation();
		StringBuilder where = new StringBuilder(" WHERE 1 = 1");
		MapSqlParameterSource p = new MapSqlParameterSource();
		if (scope != null) {
			if (!loc) {
				throw StockException.invalid("The audit log needs the location columns on t_inventory_audit to be "
						+ "limited to a location: run AMRIT-DB migration V165 (db/inventory_audit_location.sql)");
			}
			where.append(" AND a.").append(scope[0]).append(" = :scope");
			p.addValue("scope", scope[1]);
		}
		add(where, p, f, "entityType", " AND a.EntityType = :entityType");
		add(where, p, f, "action", " AND a.Action = :action");
		if (f.get("userName") != null && !f.get("userName").isBlank()) {
			where.append(" AND a.CreatedBy LIKE :userName");
			p.addValue("userName", "%" + f.get("userName").trim() + "%");
		}
		addInt(where, p, f, "entityID", " AND a.EntityID = :entityID");
		if (loc) {
			addInt(where, p, f, "stateID", " AND a.StateID = :stateID");
			addInt(where, p, f, "districtID", " AND a.DistrictID = :districtID");
			addInt(where, p, f, "facilityID", " AND a.FacilityID = :facilityID");
		}
		addDate(where, p, f, "fromDate", " AND a.CreatedDate >= :fromDate");
		addDate(where, p, f, "toDate", " AND a.CreatedDate < DATE_ADD(:toDate, INTERVAL 1 DAY)");
		int pageNo = Math.max(1, intOr(f.get("pageNo"), 1));
		int pageSize = Math.min(500, Math.max(1, intOr(f.get("pageSize"), 50)));
		Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM t_inventory_audit a" + where, p, Integer.class);
		p.addValue("off", (pageNo - 1) * pageSize).addValue("size", pageSize);
		String cols = "a.AuditID, a.EntityType, a.EntityID, a.Action, a.OldValue, a.NewValue, a.CreatedBy, a.CreatedDate"
				+ (loc ? ", a.UserID, a.ProviderServiceMapID, a.StateID, a.DistrictID, a.BlockID, a.FacilityID, a.Source, "
						+ "a.FileName, (a.FileContent IS NOT NULL) AS HasFile" : "");
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + cols + " FROM t_inventory_audit a" + where
				+ " ORDER BY a.AuditID DESC LIMIT :off, :size", p);
		List<Map<String, Object>> out = new ArrayList<>();
		for (Map<String, Object> r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("auditID", r.get("AuditID"));
			m.put("entityType", r.get("EntityType"));
			m.put("entityID", r.get("EntityID"));
			m.put("action", r.get("Action"));
			m.put("oldValue", r.get("OldValue"));
			m.put("newValue", r.get("NewValue"));
			m.put("createdBy", r.get("CreatedBy"));
			m.put("createdDate", r.get("CreatedDate") == null ? null : r.get("CreatedDate").toString());
			if (loc) {
				m.put("userID", r.get("UserID"));
				m.put("providerServiceMapID", r.get("ProviderServiceMapID"));
				m.put("stateID", r.get("StateID"));
				m.put("districtID", r.get("DistrictID"));
				m.put("blockID", r.get("BlockID"));
				m.put("facilityID", r.get("FacilityID"));
				m.put("source", r.get("Source"));
				m.put("fileName", r.get("FileName"));
				Object hf = r.get("HasFile");
				m.put("hasFile", hf != null && !"0".equals(hf.toString()) && !"false".equalsIgnoreCase(hf.toString()));
			}
			out.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("pageNo", pageNo);
		res.put("pageSize", pageSize);
		res.put("totalRecords", total);
		res.put("rows", out);
		return res;
	}

	/** File kept with a bulk upload entry: {fileName, content}; same location rule as the list. */
	public Object[] file(StockContext ctx, Integer auditId) {
		Object[] scope = viewerScope(ctx);
		if (!support.auditHasLocation()) {
			throw StockException.invalid("Audit files need the file columns on t_inventory_audit: run AMRIT-DB "
					+ "migration V165 (db/inventory_audit_location.sql)");
		}
		List<Map<String, Object>> rows = jdbc.queryForList("SELECT FileName, FileContent, StateID, DistrictID, BlockID "
				+ "FROM t_inventory_audit WHERE AuditID = :id", new MapSqlParameterSource("id", auditId));
		if (rows.isEmpty() || rows.get(0).get("FileContent") == null) {
			throw StockException.invalid("Audit entry " + auditId + " has no file");
		}
		Map<String, Object> r = rows.get(0);
		if (scope != null && (r.get(scope[0]) == null || !scope[1].toString().equals(r.get(scope[0]).toString()))) {
			throw StockException.forbidden("This audit entry is outside your location");
		}
		return new Object[] { r.get("FileName"), r.get("FileContent") };
	}

	private static void add(StringBuilder w, MapSqlParameterSource p, Map<String, String> f, String key, String sql) {
		String v = f.get(key);
		if (v != null && !v.isBlank()) {
			w.append(sql);
			p.addValue(key, v.trim());
		}
	}

	private static void addInt(StringBuilder w, MapSqlParameterSource p, Map<String, String> f, String key, String sql) {
		String v = f.get(key);
		if (v != null && !v.isBlank()) {
			try {
				p.addValue(key, Integer.valueOf(v.trim()));
			} catch (NumberFormatException e) {
				throw StockException.invalid(key + " must be a whole number");
			}
			w.append(sql);
		}
	}

	private static void addDate(StringBuilder w, MapSqlParameterSource p, Map<String, String> f, String key, String sql) {
		String v = f.get(key);
		if (v != null && !v.isBlank()) {
			try {
				p.addValue(key, Date.valueOf(v.trim()));
			} catch (IllegalArgumentException e) {
				throw StockException.invalid(key + " must be yyyy-MM-dd");
			}
			w.append(sql);
		}
	}

	private static int intOr(String v, int def) {
		try {
			return v == null || v.isBlank() ? def : Integer.parseInt(v.trim());
		} catch (NumberFormatException e) {
			return def;
		}
	}

	/** Integer IDs under any of the keys, from a JSON object or an array of objects (first level). */
	public static List<Integer> ids(JsonElement body, String... keys) {
		List<Integer> out = new ArrayList<>();
		if (body == null || body.isJsonNull()) {
			return out;
		}
		JsonArray arr = new JsonArray();
		if (body.isJsonArray()) {
			arr = body.getAsJsonArray();
		} else {
			arr.add(body);
		}
		for (JsonElement e : arr) {
			if (!e.isJsonObject()) {
				continue;
			}
			for (String k : keys) {
				JsonElement v = e.getAsJsonObject().get(k);
				if (v != null && v.isJsonPrimitive()) {
					try {
						out.add(v.getAsInt());
						break;
					} catch (RuntimeException ex) {
						// not a number
					}
				}
			}
		}
		return out;
	}
}
