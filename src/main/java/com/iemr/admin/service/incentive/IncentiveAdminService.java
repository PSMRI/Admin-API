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
package com.iemr.admin.service.incentive;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.repo.incentive.IncentiveAdminDao;
import com.iemr.admin.repo.incentive.IncentiveAdminDao.Filter;

/**
 * Admin view of FLW incentives of all ASHAs: the incentive master, the incentive records with
 * their filters and totals, an ASHA-wise summary and the documents of a record. Read only.
 */
@Service
public class IncentiveAdminService {

	public static final int MAX_PAGE_SIZE = 200;

	/** incentive_activity_record.approval_status codes (FLW IncentiveApprovalStatus). */
	private static final Map<Integer, String> APPROVAL_STATUSES = new LinkedHashMap<>();

	static {
		APPROVAL_STATUSES.put(101, "Verified");
		APPROVAL_STATUSES.put(102, "Pending");
		APPROVAL_STATUSES.put(103, "Rejected");
		APPROVAL_STATUSES.put(104, "Overdue");
		APPROVAL_STATUSES.put(105, "Approved");
	}

	private final IncentiveAdminDao dao;

	public IncentiveAdminService(IncentiveAdminDao dao) {
		this.dao = dao;
	}

	/** Options of the screen's filters: states, districts, groups, activities, approval statuses. */
	@Transactional(readOnly = true)
	public Map<String, Object> filters() {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("states", dao.states());
		out.put("districts", dao.districts());
		out.put("groups", dao.groups());
		out.put("activities", dao.activities());
		out.put("approvalStatuses", APPROVAL_STATUSES.entrySet().stream()
				.map(e -> Map.<String, Object>of("code", e.getKey(), "label", e.getValue())).toList());
		return out;
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> master(Map<String, String> p) {
		return dao.master(integer(p, "stateCode"), text(p, "group"), text(p, "search"),
				Boolean.TRUE.equals(bool(p, "includeDeleted")));
	}

	/** { rows, totals, pageNo, pageSize } */
	@Transactional(readOnly = true)
	public Map<String, Object> records(Map<String, String> p) {
		Filter f = filter(p);
		int pageNo = pageNo(p);
		int pageSize = pageSize(p);
		List<Map<String, Object>> rows = dao.records(f, pageNo, pageSize);
		rows.forEach(this::addStatusLabel);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("rows", rows);
		out.put("totals", dao.recordTotals(f));
		out.put("pageNo", pageNo);
		out.put("pageSize", pageSize);
		return out;
	}

	/** { rows, total, pageNo, pageSize } */
	@Transactional(readOnly = true)
	public Map<String, Object> ashaSummary(Map<String, String> p) {
		Filter f = filter(p);
		int pageNo = pageNo(p);
		int pageSize = pageSize(p);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("rows", dao.ashaSummary(f, pageNo, pageSize));
		out.put("total", dao.ashaCount(f));
		out.put("pageNo", pageNo);
		out.put("pageSize", pageSize);
		return out;
	}

	/** { record, docs } */
	@Transactional(readOnly = true)
	public Map<String, Object> docs(Long recordId) {
		if (recordId == null) {
			throw new IllegalArgumentException("Incentive record id is required");
		}
		Map<String, Object> record = dao.record(recordId);
		if (record == null) {
			throw new IllegalArgumentException("Incentive record " + recordId + " not found");
		}
		addStatusLabel(record);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("record", record);
		out.put("docs", dao.docs(recordId));
		return out;
	}

	private void addStatusLabel(Map<String, Object> row) {
		Object code = row.get("approvalStatus");
		row.put("approvalStatusLabel", code instanceof Number n ? APPROVAL_STATUSES.get(n.intValue()) : null);
	}

	private static Filter filter(Map<String, String> p) {
		Filter f = new Filter();
		f.stateId = integer(p, "stateId");
		f.districtId = integer(p, "districtId");
		f.ashaId = integer(p, "ashaId");
		Integer activityId = integer(p, "activityId");
		f.activityId = activityId == null ? null : activityId.longValue();
		f.group = text(p, "group");
		f.fromDate = date(p, "fromDate");
		f.toDate = date(p, "toDate");
		if (f.fromDate != null && f.toDate != null && f.fromDate.compareTo(f.toDate) > 0) {
			throw new IllegalArgumentException("From Date cannot be after To Date");
		}
		f.approvalStatus = integer(p, "approvalStatus");
		f.eligible = bool(p, "isEligible");
		f.claimed = bool(p, "isClaimed");
		f.hasDoc = bool(p, "hasDoc");
		f.search = text(p, "search");
		f.ashaName = text(p, "ashaName");
		return f;
	}

	private static int pageNo(Map<String, String> p) {
		Integer n = integer(p, "pageNo");
		return n == null || n < 1 ? 1 : n;
	}

	private static int pageSize(Map<String, String> p) {
		Integer n = integer(p, "pageSize");
		return n == null || n < 1 ? 25 : Math.min(n, MAX_PAGE_SIZE);
	}

	private static String text(Map<String, String> p, String key) {
		String v = p == null ? null : p.get(key);
		return v == null || v.isBlank() || "null".equalsIgnoreCase(v.trim()) ? null : v.trim();
	}

	private static Integer integer(Map<String, String> p, String key) {
		String v = text(p, key);
		if (v == null) {
			return null;
		}
		try {
			return Integer.valueOf(v);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(key + " must be a number");
		}
	}

	private static Boolean bool(Map<String, String> p, String key) {
		String v = text(p, key);
		if (v == null) {
			return null;
		}
		if ("true".equalsIgnoreCase(v) || "1".equals(v)) {
			return true;
		}
		if ("false".equalsIgnoreCase(v) || "0".equals(v)) {
			return false;
		}
		throw new IllegalArgumentException(key + " must be true or false");
	}

	private static String date(Map<String, String> p, String key) {
		String v = text(p, key);
		if (v == null) {
			return null;
		}
		try {
			return LocalDate.parse(v.length() > 10 ? v.substring(0, 10) : v).toString();
		} catch (DateTimeParseException e) {
			throw new IllegalArgumentException(key + " must be yyyy-MM-dd");
		}
	}
}
