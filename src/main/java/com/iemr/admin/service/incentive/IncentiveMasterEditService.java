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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.repo.incentive.IncentiveAdminDao;

/**
 * Edits one incentive master activity (db_iemr.m_incentive_activity) from the Admin incentive
 * screen. Only the fields sent are changed; updated_by / updated_date are set.
 */
@Service
public class IncentiveMasterEditService {

	/** Request field -> column. id, state, district and the audit columns are not editable. */
	private static final Map<String, String> COLUMNS = new LinkedHashMap<>();

	static {
		COLUMNS.put("activityName", "activity_name");
		COLUMNS.put("description", "activity_description");
		COLUMNS.put("rate", "rate_per_activity");
		COLUMNS.put("paymentParameter", "payment_parameter");
		COLUMNS.put("groupName", "group_name");
		COLUMNS.put("groupCategoryName", "group_category_name");
		COLUMNS.put("fmrCode", "fmr_code");
		COLUMNS.put("fmrCodeOld", "fmr_code_old");
		COLUMNS.put("stateActivityCode", "state_activity_code");
		COLUMNS.put("isDefaultActivity", "is_default_activity");
		COLUMNS.put("isDeleted", "is_deleted");
	}

	private final IncentiveAdminDao dao;

	public IncentiveMasterEditService(IncentiveAdminDao dao) {
		this.dao = dao;
	}

	/**
	 * Body: {id, and any of activityName, description, rate, paymentParameter, groupName,
	 * groupCategoryName, fmrCode, fmrCodeOld, stateActivityCode, isDefaultActivity, isDeleted}.
	 * Blank text and a blank SSD code are saved as NULL; activity name, group and rate cannot be blank.
	 */
	@Transactional
	public Map<String, Object> update(Map<String, Object> body, String user) {
		Long id = longOf(body.get("id"));
		if (id == null) {
			throw new IllegalArgumentException("id is required");
		}
		Map<String, Object> current = dao.activityById(id);
		if (current == null) {
			throw new IllegalArgumentException("Incentive activity " + id + " not found");
		}
		Map<String, Object> values = new LinkedHashMap<>();
		for (Map.Entry<String, String> c : COLUMNS.entrySet()) {
			if (body.containsKey(c.getKey())) {
				values.put(c.getValue(), value(c.getKey(), body.get(c.getKey())));
			}
		}
		if (values.isEmpty()) {
			throw new IllegalArgumentException("Nothing to update");
		}
		String name = values.containsKey("activity_name") ? (String) values.get("activity_name")
				: (String) current.get("activityName");
		String group = values.containsKey("group_name") ? (String) values.get("group_name")
				: (String) current.get("groupName");
		boolean deleted = values.containsKey("is_deleted") ? Boolean.TRUE.equals(values.get("is_deleted"))
				: Boolean.TRUE.equals(current.get("isDeleted"));
		if ((values.containsKey("activity_name") || values.containsKey("group_name") || values.containsKey("is_deleted"))
				&& !deleted && dao.activityExistsOther(name, group, intOf(current.get("stateCode")), id)) {
			throw new IllegalArgumentException("Activity " + name + " is already in " + group + " for this state");
		}
		dao.updateActivity(id, values, user);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", id);
		out.put("updated", true);
		out.put("fields", List.copyOf(values.keySet()));
		return out;
	}

	private static Object value(String field, Object raw) {
		switch (field) {
		case "activityName": {
			String s = text(raw);
			if (s == null) {
				throw new IllegalArgumentException("Activity name cannot be blank");
			}
			return s.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]+", "_");
		}
		case "groupName": {
			String s = text(raw);
			if (s == null) {
				throw new IllegalArgumentException("Group cannot be blank");
			}
			return s;
		}
		case "rate": {
			Integer r = intOf(raw);
			if (r == null || r < 0) {
				throw new IllegalArgumentException("Rate is required and cannot be negative");
			}
			return r;
		}
		case "stateActivityCode": {
			Integer code = intOf(raw);
			if (code != null && code < 0) {
				throw new IllegalArgumentException("SSD code cannot be negative");
			}
			return code;
		}
		case "isDefaultActivity":
		case "isDeleted":
			return bool(raw);
		default:
			return text(raw);
		}
	}

	private static String text(Object v) {
		if (v == null) {
			return null;
		}
		String s = v.toString().trim();
		return s.isEmpty() ? null : s;
	}

	private static Integer intOf(Object v) {
		String s = text(v);
		if (s == null) {
			return null;
		}
		try {
			return (int) Math.round(Double.parseDouble(s));
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Not a number: " + s);
		}
	}

	private static Long longOf(Object v) {
		Integer i = intOf(v);
		return i == null ? null : i.longValue();
	}

	private static boolean bool(Object v) {
		if (v instanceof Boolean b) {
			return b;
		}
		String s = text(v);
		return s != null && ("true".equalsIgnoreCase(s) || "1".equals(s) || "yes".equalsIgnoreCase(s));
	}
}
