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
package com.iemr.admin.repo.incentive;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Read-only queries for the admin incentive screens, on the FLW tables in db_iemr:
 * m_incentive_activity (master), incentive_activity_record (one row per incentive earned by an
 * ASHA) and incentive_activity_doc (the images / files of the form an incentive came from). The
 * ASHA's name comes from m_User, her state and district from v_userservicerolemapping.
 */
@Repository
public class IncentiveAdminDao {

	/** Filters of the records and ASHA summary lists; null = no filter. */
	public static class Filter {
		public Integer stateId;
		public Integer districtId;
		public Integer ashaId;
		public Long activityId;
		public String group;
		/** created_date from (inclusive), yyyy-MM-dd. */
		public String fromDate;
		/** created_date to (inclusive), yyyy-MM-dd. */
		public String toDate;
		public Integer approvalStatus;
		public Boolean eligible;
		public Boolean claimed;
		public Boolean hasDoc;
		/** ASHA name / user name / employee id, beneficiary id or activity name. */
		public String search;
		/** ASHA name (first / last / full name) or user name only. */
		public String ashaName;
	}

	private static final String ROLE_ACTIVE = "v.UserServciceRoleDeleted = 0";

	private static final String STATE_NAME = "(SELECT v.StateName FROM db_iemr.v_userservicerolemapping v "
			+ "WHERE v.UserID = r.asha_id AND " + ROLE_ACTIVE + " AND v.StateName IS NOT NULL LIMIT 1)";

	private static final String DISTRICT_NAME = "(SELECT v.WorkingDistrictName FROM db_iemr.v_userservicerolemapping v "
			+ "WHERE v.UserID = r.asha_id AND " + ROLE_ACTIVE + " AND v.WorkingDistrictName IS NOT NULL LIMIT 1)";

	private static final String HAS_DOC = "EXISTS (SELECT 1 FROM db_iemr.incentive_activity_doc d "
			+ "WHERE d.incentive_record_id = r.id)";

	private static final String FROM = " FROM db_iemr.incentive_activity_record r "
			+ "LEFT JOIN db_iemr.m_incentive_activity a ON a.id = r.activity_id "
			+ "LEFT JOIN db_iemr.m_User u ON u.UserID = r.asha_id ";

	@PersistenceContext
	private EntityManager em;

	/* ------------------------------------------------------------------ */
	/* Master */
	/* ------------------------------------------------------------------ */

	/** m_incentive_activity rows with how many records and how much amount each has. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> master(Integer stateCode, String group, String search, boolean includeDeleted) {
		StringBuilder sql = new StringBuilder("SELECT a.id, a.activity_name, a.activity_description, a.group_name, "
				+ "a.group_category_name, a.payment_parameter, a.rate_per_activity, a.state_code, a.district_code, "
				+ "a.fmr_code, a.fmr_code_old, a.state_activity_code, a.is_default_activity, a.is_deleted, "
				+ "a.created_date, a.created_by, a.updated_date, a.updated_by, "
				+ "COALESCE(c.records, 0), COALESCE(c.amount, 0) "
				+ "FROM db_iemr.m_incentive_activity a LEFT JOIN (SELECT activity_id, COUNT(*) records, "
				+ "SUM(amount) amount FROM db_iemr.incentive_activity_record GROUP BY activity_id) c "
				+ "ON c.activity_id = a.id WHERE 1 = 1");
		Map<String, Object> params = new LinkedHashMap<>();
		if (!includeDeleted) {
			sql.append(" AND (a.is_deleted IS NULL OR a.is_deleted = 0)");
		}
		if (stateCode != null) {
			sql.append(" AND a.state_code = :stateCode");
			params.put("stateCode", stateCode);
		}
		if (notBlank(group)) {
			sql.append(" AND a.group_name = :grp");
			params.put("grp", group.trim());
		}
		if (notBlank(search)) {
			sql.append(" AND (a.activity_name LIKE :q OR a.activity_description LIKE :q OR a.fmr_code LIKE :q "
					+ "OR CAST(a.state_activity_code AS CHAR) LIKE :q)");
			params.put("q", like(search));
		}
		sql.append(" ORDER BY a.state_code, a.group_name, a.activity_name");
		return rows(bind(em.createNativeQuery(sql.toString()), params).getResultList(), "id", "activityName",
				"description", "groupName", "groupCategoryName", "paymentParameter", "rate", "stateCode",
				"districtCode", "fmrCode", "fmrCodeOld", "stateActivityCode", "isDefaultActivity", "isDeleted",
				"createdDate", "createdBy", "updatedDate", "updatedBy", "recordCount", "totalAmount");
	}

	/* ------------------------------------------------------------------ */
	/* SSD activity code */
	/* ------------------------------------------------------------------ */

	/** Active (not deleted) activities of a state, for matching against the SSD activity list. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> activeMasterOfState(Integer stateCode) {
		return rows(em.createNativeQuery("SELECT a.id, a.activity_name, a.activity_description, a.group_name, "
				+ "a.rate_per_activity, a.state_activity_code FROM db_iemr.m_incentive_activity a "
				+ "WHERE a.state_code = :stateCode AND (a.is_deleted IS NULL OR a.is_deleted = 0) ORDER BY a.id")
				.setParameter("stateCode", stateCode).getResultList(), "id", "activityName", "description",
				"groupName", "rate", "stateActivityCode");
	}

	/** Sets state_activity_code (the SSD activity id) of one activity; returns rows updated. */
	public int updateSsdCode(Long activityId, Integer ssdCode, String updatedBy) {
		return em.createNativeQuery("UPDATE db_iemr.m_incentive_activity SET state_activity_code = :code, "
				+ "updated_by = :by, updated_date = NOW() WHERE id = :id").setParameter("code", ssdCode)
				.setParameter("by", updatedBy).setParameter("id", activityId).executeUpdate();
	}

	/** One master activity (id, activityName, groupName, stateCode, isDeleted), or null. */
	@SuppressWarnings("unchecked")
	public Map<String, Object> activityById(Long id) {
		List<Map<String, Object>> r = rows(em.createNativeQuery("SELECT a.id, a.activity_name, a.group_name, "
				+ "a.state_code, a.is_deleted FROM db_iemr.m_incentive_activity a WHERE a.id = :id")
				.setParameter("id", id).getResultList(), "id", "activityName", "groupName", "stateCode", "isDeleted");
		return r.isEmpty() ? null : r.get(0);
	}

	/** True when another (not deleted) activity of the state has this name and group. */
	public boolean activityExistsOther(String name, String group, Integer stateCode, Long id) {
		Object n = em.createNativeQuery("SELECT COUNT(*) FROM db_iemr.m_incentive_activity WHERE activity_name = :name "
				+ "AND group_name = :grp AND state_code <=> :stateCode AND id <> :id "
				+ "AND (is_deleted IS NULL OR is_deleted = 0)").setParameter("name", name).setParameter("grp", group)
				.setParameter("stateCode", stateCode).setParameter("id", id).getSingleResult();
		return n != null && ((Number) n).longValue() > 0;
	}

	/**
	 * Sets the given columns of one activity (column names come from IncentiveMasterEditService's
	 * fixed list, never from the request) and updated_by / updated_date.
	 */
	public int updateActivity(Long id, Map<String, Object> columnValues, String updatedBy) {
		StringBuilder sql = new StringBuilder("UPDATE db_iemr.m_incentive_activity SET ");
		Map<String, Object> params = new LinkedHashMap<>();
		int i = 0;
		for (Map.Entry<String, Object> e : columnValues.entrySet()) {
			if (!e.getKey().matches("[a-z_]+")) {
				throw new IllegalArgumentException("Invalid column " + e.getKey());
			}
			sql.append(e.getKey()).append(" = :p").append(i).append(", ");
			params.put("p" + i, e.getValue());
			i++;
		}
		sql.append("updated_by = :by, updated_date = NOW() WHERE id = :id");
		Query q = em.createNativeQuery(sql.toString());
		params.forEach(q::setParameter);
		return q.setParameter("by", updatedBy).setParameter("id", id).executeUpdate();
	}

	/** True when an activity of this name and group is already in the state's master (not deleted). */
	public boolean activityExists(String name, String group, Integer stateCode) {
		Object n = em.createNativeQuery("SELECT COUNT(*) FROM db_iemr.m_incentive_activity WHERE activity_name = :name "
				+ "AND group_name = :grp AND state_code = :stateCode AND (is_deleted IS NULL OR is_deleted = 0)")
				.setParameter("name", name).setParameter("grp", group).setParameter("stateCode", stateCode)
				.getSingleResult();
		return n != null && ((Number) n).longValue() > 0;
	}

	/** Adds an activity from the SSD list to m_incentive_activity. */
	public int insertActivity(String name, String description, String paymentParameter, Integer rate,
			Integer stateCode, String group, Integer ssdCode, String createdBy) {
		return em.createNativeQuery("INSERT INTO db_iemr.m_incentive_activity (activity_name, activity_description, "
				+ "payment_parameter, rate_per_activity, state_code, group_name, state_activity_code, is_deleted, "
				+ "is_default_activity, created_date, created_by, updated_date, updated_by) VALUES (:name, :descr, "
				+ ":param, :rate, :stateCode, :grp, :code, 0, 0, NOW(), :by, NOW(), :by)")
				.setParameter("name", name).setParameter("descr", description).setParameter("param", paymentParameter)
				.setParameter("rate", rate).setParameter("stateCode", stateCode).setParameter("grp", group)
				.setParameter("code", ssdCode).setParameter("by", createdBy).executeUpdate();
	}

	/* ------------------------------------------------------------------ */
	/* Records */
	/* ------------------------------------------------------------------ */

	/** One page of incentive records of all ASHAs, newest first. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> records(Filter f, int pageNo, int pageSize) {
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(f, params);
		String sql = "SELECT r.id, r.activity_id, a.activity_name, a.activity_description, a.group_name, "
				+ "a.state_activity_code, a.fmr_code, r.asha_id, " + ashaName() + ", u.UserName, u.EmployeeID, "
				+ STATE_NAME + ", " + DISTRICT_NAME + ", r.ben_id, "
				+ "COALESCE(NULLIF(TRIM(r.name), ''), (SELECT d.ben_name FROM db_iemr.incentive_activity_doc d "
				+ "WHERE d.incentive_record_id = r.id AND d.ben_name IS NOT NULL AND d.ben_name <> '' LIMIT 1)), "
				+ "r.amount, r.start_date, r.end_date, r.created_date, r.created_by, r.approval_status, "
				+ "r.is_eligible, r.is_claimed, r.calimed_date, r.approval_date, r.verifiedBy_userName, r.reason, "
				+ "r.other_reason, r.is_default_activity, (SELECT COUNT(*) FROM db_iemr.incentive_activity_doc d "
				+ "WHERE d.incentive_record_id = r.id)" + FROM + where + " ORDER BY r.created_date DESC, r.id DESC";
		Query q = bind(em.createNativeQuery(sql), params);
		q.setFirstResult((pageNo - 1) * pageSize);
		q.setMaxResults(pageSize);
		return rows(q.getResultList(), "id", "activityId", "activityName", "activityDescription", "groupName",
				"stateActivityCode", "fmrCode", "ashaId", "ashaName", "ashaUserName", "ashaEmployeeId", "stateName",
				"districtName", "benId", "benName", "amount", "startDate", "endDate", "createdDate", "createdBy",
				"approvalStatus", "isEligible", "isClaimed", "claimedDate", "approvalDate", "verifiedByUserName",
				"reason", "otherReason", "isDefaultActivity", "docCount");
	}

	/** Totals of the records matching the filter. */
	public Map<String, Object> recordTotals(Filter f) {
		Map<String, Object> params = new LinkedHashMap<>();
		String sql = "SELECT COUNT(*), COALESCE(SUM(r.amount), 0), COALESCE(SUM(r.is_eligible = 1), 0), "
				+ "COALESCE(SUM(" + HAS_DOC + "), 0), COUNT(DISTINCT r.asha_id), "
				+ "COALESCE(SUM(r.approval_status = 105), 0), COALESCE(SUM(r.approval_status = 101), 0), "
				+ "COALESCE(SUM(r.approval_status = 102), 0), COALESCE(SUM(r.approval_status = 103), 0)" + FROM
				+ where(f, params);
		Object[] row = (Object[]) bind(em.createNativeQuery(sql), params).getSingleResult();
		return rows(List.<Object[]>of(row), "totalRecords", "totalAmount", "eligibleRecords", "recordsWithDoc",
				"ashaCount", "approved", "verified", "pending", "rejected").get(0);
	}

	/* ------------------------------------------------------------------ */
	/* ASHA summary */
	/* ------------------------------------------------------------------ */

	/** One page of ASHAs with the count and amount of their incentive records, highest amount first. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> ashaSummary(Filter f, int pageNo, int pageSize) {
		Map<String, Object> params = new LinkedHashMap<>();
		String sql = "SELECT r.asha_id, " + ashaName() + ", u.UserName, u.EmployeeID, " + STATE_NAME + ", "
				+ DISTRICT_NAME + ", COUNT(*), COALESCE(SUM(r.amount), 0), COALESCE(SUM(r.is_eligible = 1), 0), "
				+ "COALESCE(SUM(" + HAS_DOC + "), 0), COALESCE(SUM(r.approval_status = 105), 0), "
				+ "COALESCE(SUM(r.approval_status = 101), 0), COALESCE(SUM(r.approval_status = 102), 0), "
				+ "COALESCE(SUM(r.approval_status = 103), 0), COALESCE(SUM(r.is_claimed = 1), 0), "
				+ "MAX(r.created_date)" + FROM + where(f, params)
				+ " GROUP BY r.asha_id, u.FirstName, u.LastName, u.UserName, u.EmployeeID"
				+ " ORDER BY 8 DESC, r.asha_id";
		Query q = bind(em.createNativeQuery(sql), params);
		q.setFirstResult((pageNo - 1) * pageSize);
		q.setMaxResults(pageSize);
		return rows(q.getResultList(), "ashaId", "ashaName", "ashaUserName", "ashaEmployeeId", "stateName",
				"districtName", "records", "amount", "eligibleRecords", "recordsWithDoc", "approved", "verified",
				"pending", "rejected", "claimed", "lastRecordDate");
	}

	/** Number of ASHAs matching the filter. */
	public long ashaCount(Filter f) {
		Map<String, Object> params = new LinkedHashMap<>();
		Object n = bind(em.createNativeQuery("SELECT COUNT(DISTINCT r.asha_id)" + FROM + where(f, params)), params)
				.getSingleResult();
		return n == null ? 0 : ((Number) n).longValue();
	}

	/* ------------------------------------------------------------------ */
	/* Documents */
	/* ------------------------------------------------------------------ */

	/** Documents of one incentive record, with their content (Base64 image / file path). */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> docs(Long recordId) {
		return rows(em.createNativeQuery("SELECT d.id, d.incentive_record_id, d.ben_id, d.ben_name, d.source_table, "
				+ "d.doc, d.created_date FROM db_iemr.incentive_activity_doc d WHERE d.incentive_record_id = :id "
				+ "ORDER BY d.id").setParameter("id", recordId).getResultList(), "id", "incentiveRecordId", "benId",
				"benName", "sourceTable", "doc", "createdDate");
	}

	/** The record a document list belongs to (same columns as records()), or null. */
	public Map<String, Object> record(Long recordId) {
		Map<String, Object> params = new LinkedHashMap<>();
		params.put("recordId", recordId);
		List<Map<String, Object>> list = recordsWhere(" WHERE r.id = :recordId", params);
		return list.isEmpty() ? null : list.get(0);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> recordsWhere(String where, Map<String, Object> params) {
		String sql = "SELECT r.id, r.activity_id, a.activity_name, a.group_name, r.asha_id, " + ashaName()
				+ ", u.UserName, u.EmployeeID, " + STATE_NAME + ", " + DISTRICT_NAME + ", r.ben_id, r.name, "
				+ "r.amount, r.created_date, r.approval_status, r.is_eligible" + FROM + where;
		return rows(bind(em.createNativeQuery(sql), params).getResultList(), "id", "activityId", "activityName",
				"groupName", "ashaId", "ashaName", "ashaUserName", "ashaEmployeeId", "stateName", "districtName",
				"benId", "benName", "amount", "createdDate", "approvalStatus", "isEligible");
	}

	/* ------------------------------------------------------------------ */
	/* Filter options */
	/* ------------------------------------------------------------------ */

	/** States of ASHAs who have incentive records. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> states() {
		return rows(em.createNativeQuery("SELECT DISTINCT v.StateID, v.StateName FROM db_iemr.v_userservicerolemapping v "
				+ "WHERE " + ROLE_ACTIVE + " AND v.StateID IS NOT NULL AND EXISTS (SELECT 1 FROM "
				+ "db_iemr.incentive_activity_record r WHERE r.asha_id = v.UserID) ORDER BY v.StateName")
				.getResultList(), "stateId", "stateName");
	}

	/** Districts of ASHAs who have incentive records. */
	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> districts() {
		return rows(em.createNativeQuery("SELECT DISTINCT v.WorkingDistrictID, v.WorkingDistrictName, v.StateID "
				+ "FROM db_iemr.v_userservicerolemapping v WHERE " + ROLE_ACTIVE + " AND v.WorkingDistrictID IS NOT NULL "
				+ "AND EXISTS (SELECT 1 FROM db_iemr.incentive_activity_record r WHERE r.asha_id = v.UserID) "
				+ "ORDER BY v.WorkingDistrictName").getResultList(), "districtId", "districtName", "stateId");
	}

	@SuppressWarnings("unchecked")
	public List<String> groups() {
		List<String> out = new ArrayList<>();
		for (Object o : em.createNativeQuery("SELECT DISTINCT group_name FROM db_iemr.m_incentive_activity "
				+ "WHERE group_name IS NOT NULL AND (is_deleted IS NULL OR is_deleted = 0) ORDER BY group_name")
				.getResultList()) {
			out.add(o.toString());
		}
		return out;
	}

	@SuppressWarnings("unchecked")
	public List<Map<String, Object>> activities() {
		return rows(em.createNativeQuery("SELECT id, activity_name, group_name, state_code FROM "
				+ "db_iemr.m_incentive_activity WHERE (is_deleted IS NULL OR is_deleted = 0) "
				+ "ORDER BY group_name, activity_name").getResultList(), "id", "activityName", "groupName",
				"stateCode");
	}

	/* ------------------------------------------------------------------ */
	/* Helpers */
	/* ------------------------------------------------------------------ */

	private static String ashaName() {
		return "TRIM(CONCAT(COALESCE(u.FirstName, ''), ' ', COALESCE(u.LastName, '')))";
	}

	private static String where(Filter f, Map<String, Object> params) {
		StringBuilder w = new StringBuilder(" WHERE 1 = 1");
		if (f == null) {
			return w.toString();
		}
		if (f.stateId != null || f.districtId != null) {
			w.append(" AND EXISTS (SELECT 1 FROM db_iemr.v_userservicerolemapping v WHERE v.UserID = r.asha_id AND ")
					.append(ROLE_ACTIVE);
			if (f.stateId != null) {
				w.append(" AND v.StateID = :stateId");
				params.put("stateId", f.stateId);
			}
			if (f.districtId != null) {
				w.append(" AND v.WorkingDistrictID = :districtId");
				params.put("districtId", f.districtId);
			}
			w.append(")");
		}
		if (f.ashaId != null) {
			w.append(" AND r.asha_id = :ashaId");
			params.put("ashaId", f.ashaId);
		}
		if (f.activityId != null) {
			w.append(" AND r.activity_id = :activityId");
			params.put("activityId", f.activityId);
		}
		if (notBlank(f.group)) {
			w.append(" AND a.group_name = :grp");
			params.put("grp", f.group.trim());
		}
		if (notBlank(f.fromDate)) {
			w.append(" AND r.created_date >= :fromDate");
			params.put("fromDate", java.sql.Date.valueOf(f.fromDate.trim()));
		}
		if (notBlank(f.toDate)) {
			w.append(" AND r.created_date < DATE_ADD(:toDate, INTERVAL 1 DAY)");
			params.put("toDate", java.sql.Date.valueOf(f.toDate.trim()));
		}
		if (f.approvalStatus != null) {
			w.append(" AND r.approval_status = :approvalStatus");
			params.put("approvalStatus", f.approvalStatus);
		}
		if (f.eligible != null) {
			w.append(f.eligible ? " AND r.is_eligible = 1" : " AND (r.is_eligible = 0 OR r.is_eligible IS NULL)");
		}
		if (f.claimed != null) {
			w.append(f.claimed ? " AND r.is_claimed = 1" : " AND (r.is_claimed = 0 OR r.is_claimed IS NULL)");
		}
		if (f.hasDoc != null) {
			w.append(f.hasDoc ? " AND " : " AND NOT ").append(HAS_DOC);
		}
		if (notBlank(f.search)) {
			w.append(" AND (u.FirstName LIKE :q OR u.LastName LIKE :q OR u.UserName LIKE :q OR u.EmployeeID LIKE :q "
					+ "OR a.activity_name LIKE :q OR CAST(r.ben_id AS CHAR) LIKE :q OR r.name LIKE :q)");
			params.put("q", like(f.search));
		}
		if (notBlank(f.ashaName)) {
			w.append(" AND (u.FirstName LIKE :ashaName OR u.LastName LIKE :ashaName OR u.UserName LIKE :ashaName "
					+ "OR CONCAT(COALESCE(u.FirstName, ''), ' ', COALESCE(u.LastName, '')) LIKE :ashaName)");
			params.put("ashaName", like(f.ashaName));
		}
		return w.toString();
	}

	private static Query bind(Query q, Map<String, Object> params) {
		params.forEach(q::setParameter);
		return q;
	}

	private static boolean notBlank(String s) {
		return s != null && !s.isBlank();
	}

	private static String like(String s) {
		return "%" + s.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
	}

	/** Result rows as maps keyed by the given names; dates as "yyyy-MM-dd HH:mm:ss", numbers as numbers. */
	private static List<Map<String, Object>> rows(List<?> result, String... keys) {
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object row : result) {
			Object[] cols = row instanceof Object[] a ? a : new Object[] { row };
			Map<String, Object> m = new LinkedHashMap<>();
			for (int i = 0; i < keys.length && i < cols.length; i++) {
				m.put(keys[i], value(cols[i]));
			}
			out.add(m);
		}
		return out;
	}

	private static Object value(Object v) {
		if (v instanceof Timestamp t) {
			String s = t.toString();
			return s.endsWith(".0") ? s.substring(0, s.length() - 2) : s;
		}
		if (v instanceof java.util.Date d) {
			return d.toString();
		}
		if (v instanceof BigInteger b) {
			return b.longValue();
		}
		if (v instanceof BigDecimal b) {
			return b.stripTrailingZeros().scale() <= 0 ? (Object) b.longValue() : b.doubleValue();
		}
		if (v instanceof Byte b) {
			return b != 0;
		}
		if (v instanceof byte[] b) {
			return new String(b);
		}
		return v;
	}
}
