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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.repo.incentive.IncentiveAdminDao;

/**
 * Incentive master vs the SSD portal activity list. The SSD activity_id is our
 * m_incentive_activity.state_activity_code. For each SSD activity:
 * <ul>
 * <li>MATCHED: an activity has that code and its description matches the SSD name;</li>
 * <li>CODE_MATCH_DESC_DIFF: an activity has that code but its description differs;</li>
 * <li>DESC_MATCH: no activity has the code, but one's description matches the SSD name - the
 * admin can set its SSD code;</li>
 * <li>NOT_IN_MASTER: nothing matches - the admin can add it to the master.</li>
 * </ul>
 * Master activities whose SSD code is not in the SSD list are listed as NOT_IN_SSD.
 */
@Service
public class IncentiveSsdService {

	/** Description similarity (0..1) from which an activity is offered as a match. */
	private static final double MATCH_SCORE = 0.75;

	private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList("for", "of", "the", "and", "to", "in",
			"a", "an", "by", "at", "on", "with", "per", "up", "rs", "asha", "incentive", "incentives", "inceptive"));

	private final IncentiveAdminDao dao;
	private final SsdActivityClient client;

	public IncentiveSsdService(IncentiveAdminDao dao, SsdActivityClient client) {
		this.dao = dao;
		this.client = client;
	}

	/** { stateCode, summary, rows, notInSsd } */
	@Transactional(readOnly = true)
	public Map<String, Object> compare(Integer stateCode) {
		int state = stateCode == null ? 5 : stateCode;
		List<Map<String, Object>> master = dao.activeMasterOfState(state);
		List<Map<String, Object>> ssd = client.fetch();

		Map<Integer, List<Map<String, Object>>> byCode = new HashMap<>();
		for (Map<String, Object> m : master) {
			Integer code = intOf(m.get("stateActivityCode"));
			if (code != null) {
				byCode.computeIfAbsent(code, k -> new ArrayList<>()).add(m);
			}
		}

		List<Map<String, Object>> rows = new ArrayList<>();
		Map<String, Integer> summary = new LinkedHashMap<>();
		for (String s : List.of("MATCHED", "CODE_MATCH_DESC_DIFF", "DESC_MATCH", "NOT_IN_MASTER")) {
			summary.put(s, 0);
		}
		Set<Integer> ssdIds = new HashSet<>();
		for (Map<String, Object> a : ssd) {
			Integer ssdId = intOf(a.get("ssdActivityId"));
			ssdIds.add(ssdId);
			String ssdName = (String) a.get("activityName");
			Map<String, Object> row = new LinkedHashMap<>(a);

			List<Map<String, Object>> withCode = byCode.getOrDefault(ssdId, List.of());
			String status;
			List<Map<String, Object>> candidates;
			if (!withCode.isEmpty()) {
				candidates = withCode.stream().map(m -> candidate(m, ssdName, a.get("amount")))
						.collect(Collectors.toList());
				boolean descOk = candidates.stream().anyMatch(c -> (double) c.get("score") >= MATCH_SCORE);
				status = descOk ? "MATCHED" : "CODE_MATCH_DESC_DIFF";
			} else {
				candidates = master.stream().map(m -> candidate(m, ssdName, a.get("amount")))
						.filter(c -> (double) c.get("score") >= MATCH_SCORE)
						.sorted((x, y) -> Double.compare((double) y.get("score"), (double) x.get("score")))
						.limit(5).collect(Collectors.toList());
				status = candidates.isEmpty() ? "NOT_IN_MASTER" : "DESC_MATCH";
			}
			row.put("status", status);
			row.put("ssdStatus", a.get("status"));
			row.put("candidates", candidates);
			summary.merge(status, 1, Integer::sum);
			rows.add(row);
		}

		List<Map<String, Object>> notInSsd = master.stream()
				.filter(m -> intOf(m.get("stateActivityCode")) != null
						&& !ssdIds.contains(intOf(m.get("stateActivityCode"))))
				.collect(Collectors.toList());

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("stateCode", state);
		out.put("ssdCount", ssd.size());
		out.put("masterCount", master.size());
		out.put("summary", summary);
		out.put("notInSsdCount", notInSsd.size());
		out.put("rows", rows);
		out.put("notInSsd", notInSsd);
		return out;
	}

	/** Sets the SSD code (state_activity_code) of a master activity. */
	@Transactional
	public Map<String, Object> updateCode(Long activityId, Integer ssdCode, String user) {
		if (activityId == null || ssdCode == null) {
			throw new IllegalArgumentException("activityId and ssdActivityId are required");
		}
		if (dao.updateSsdCode(activityId, ssdCode, user) == 0) {
			throw new IllegalArgumentException("Incentive activity " + activityId + " not found");
		}
		return Map.of("activityId", activityId, "stateActivityCode", ssdCode, "updated", true);
	}

	/** Adds an SSD activity to the master. */
	@Transactional
	public Map<String, Object> add(Map<String, Object> req, String user) {
		Integer ssdCode = intOf(req.get("ssdActivityId"));
		String name = text(req.get("activityName"));
		String group = text(req.get("groupName"));
		String description = text(req.get("description"));
		Integer stateCode = intOf(req.get("stateCode"));
		Integer rate = intOf(req.get("rate"));
		if (ssdCode == null || name == null || group == null || stateCode == null || rate == null) {
			throw new IllegalArgumentException("SSD activity, activity name, group, state and rate are required");
		}
		if (rate < 0) {
			throw new IllegalArgumentException("Rate cannot be negative");
		}
		name = name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]+", "_");
		if (dao.activityExists(name, group, stateCode)) {
			throw new IllegalArgumentException("Activity " + name + " is already in " + group + " for this state");
		}
		dao.insertActivity(name, description, text(req.get("paymentParameter")), rate, stateCode, group, ssdCode,
				user);
		return Map.of("activityName", name, "groupName", group, "stateActivityCode", ssdCode, "added", true);
	}

	private static Map<String, Object> candidate(Map<String, Object> m, String ssdName, Object ssdAmount) {
		Map<String, Object> c = new LinkedHashMap<>(m);
		double score = Math.max(similarity((String) m.get("description"), ssdName),
				similarity((String) m.get("activityName"), ssdName));
		c.put("score", Math.round(score * 100) / 100.0);
		Integer rate = intOf(m.get("rate"));
		Integer amt = intOf(ssdAmount);
		c.put("rateDiffers", rate != null && amt != null && !rate.equals(amt));
		return c;
	}

	/** Dice coefficient of the significant words; 1 when the normalised texts are equal. */
	static double similarity(String a, String b) {
		String na = normalise(a);
		String nb = normalise(b);
		if (na.isEmpty() || nb.isEmpty()) {
			return 0;
		}
		if (na.equals(nb)) {
			return 1;
		}
		Set<String> ta = words(na);
		Set<String> tb = words(nb);
		if (ta.isEmpty() || tb.isEmpty()) {
			return 0;
		}
		Set<String> both = new HashSet<>(ta);
		both.retainAll(tb);
		return 2.0 * both.size() / (ta.size() + tb.size());
	}

	private static String normalise(String s) {
		return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('_', ' ').replaceAll("[^a-z0-9]+", " ").trim();
	}

	private static Set<String> words(String normalised) {
		Set<String> out = new HashSet<>();
		for (String w : normalised.split(" ")) {
			if (!w.isEmpty() && !STOP_WORDS.contains(w)) {
				out.add(w.length() > 4 && w.endsWith("s") ? w.substring(0, w.length() - 1) : w);
			}
		}
		return out;
	}

	private static Integer intOf(Object v) {
		if (v == null) {
			return null;
		}
		if (v instanceof Number n) {
			return (int) Math.round(n.doubleValue());
		}
		try {
			return (int) Math.round(Double.parseDouble(v.toString().trim()));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String text(Object v) {
		return v == null || v.toString().isBlank() ? null : v.toString().trim();
	}
}
