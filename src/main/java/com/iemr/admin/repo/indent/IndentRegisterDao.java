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
package com.iemr.admin.repo.indent;

import java.sql.Date;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Repository;

import com.iemr.admin.data.indent.Indent;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.TypedQuery;

/** Dynamic, paginated indent list queries (raised, forApproval, register) and counters. */
@Repository
public class IndentRegisterDao {

	public enum Sort {
		/** Newest indent first. */
		NEWEST,
		/** Pending alerts first, then oldest submitted first (approval inbox). */
		APPROVAL,
		INDENT_DATE_ASC, INDENT_DATE_DESC,
		/** pendingDays ascending = most recently submitted first. */
		PENDING_ASC, PENDING_DESC,
		STATUS_ASC, STATUS_DESC
	}

	@PersistenceContext
	private EntityManager em;

	/** Resolved criteria. Null fields are ignored. */
	public static class Criteria {
		/** Visible stores (From or To); null = all. */
		public Collection<Integer> scope;
		/** With scope: indents raised to this user (ToUserID) are visible too. */
		public Integer orToUserId;
		/**
		 * forApproval: indents raised to one of these stores OR to approverUserId (ToUserID).
		 * Both null = not used; empty stores and null user = no match.
		 */
		public Collection<Integer> approverStores;
		public Integer approverUserId;
		/** Drafts: true = only Drafts of draftOwner are visible; false = never. */
		public boolean includeOwnDrafts;
		public Integer draftOwner;
		/** raised: fromFacilityIn holds only the caller's own stores, so their Drafts are visible. */
		public boolean draftsOfFromStores;
		public Integer fromFacilityId;
		public Integer toFacilityId;
		/** Requesting store must be one of these (location filter); empty list = no match. */
		public Collection<Integer> fromFacilityIn;
		/**
		 * Register location filter on the requesting store; indents raised to orToUserId are
		 * always kept (they are the caller's own, whatever the location). Empty = only those.
		 */
		public Collection<Integer> locationFromIn;
		/** With locationFromIn: indents raised from these stores (the caller's own) are always kept. */
		public Collection<Integer> ownFromIn;
		public String indentType;
		public Collection<String> statuses;
		public Date dateFrom;
		public Date dateTo;
		public String search;
		/** Only Submitted / Hold submitted before this. */
		public Timestamp pendingSince;
		public boolean onlyDuplicates;
		/** Used by Sort.APPROVAL to put alerts first. */
		public Timestamp alertCutoff;
	}

	public List<Indent> find(Criteria c, Sort sort, int offset, int limit) {
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(c, params, true);
		TypedQuery<Indent> q = em.createQuery("SELECT i FROM Indent i" + where + orderBy(sort, c, params),
				Indent.class);
		params.forEach(q::setParameter);
		q.setFirstResult(offset);
		q.setMaxResults(limit);
		return q.getResultList();
	}

	public long count(Criteria c) {
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(c, params, true);
		TypedQuery<Long> q = em.createQuery("SELECT COUNT(i) FROM Indent i" + where, Long.class);
		params.forEach(q::setParameter);
		return q.getSingleResult();
	}

	/** Count of indent lines matching the criteria (export limit). */
	public long countLines(Criteria c) {
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(c, params, true);
		TypedQuery<Long> q = em.createQuery("SELECT COUNT(li) FROM IndentItem li WHERE li.deleted = false "
				+ "AND li.indentId IN (SELECT i.indentId FROM Indent i" + where + ")", Long.class);
		params.forEach(q::setParameter);
		return q.getSingleResult();
	}

	/** status -> count for the criteria, ignoring the status filter (summary cards). */
	public Map<String, Long> countByStatus(Criteria c) {
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(c, params, false);
		TypedQuery<Object[]> q = em.createQuery("SELECT i.status, COUNT(i) FROM Indent i" + where + " GROUP BY i.status",
				Object[].class);
		params.forEach(q::setParameter);
		List<Object[]> rows = q.getResultList();
		Map<String, Long> out = new HashMap<>();
		for (Object[] r : rows) {
			out.put((String) r[0], ((Number) r[1]).longValue());
		}
		return out;
	}

	/** Submitted / Hold indents submitted before the cutoff, ignoring the status filter. */
	public long countPendingAlerts(Criteria c, Timestamp cutoff) {
		Map<String, Object> params = new LinkedHashMap<>();
		String where = where(c, params, false);
		params.put("alertCut", cutoff);
		TypedQuery<Long> q = em.createQuery("SELECT COUNT(i) FROM Indent i" + where
				+ " AND i.status IN ('Submitted', 'Hold') AND i.submittedDate < :alertCut", Long.class);
		params.forEach(q::setParameter);
		return q.getSingleResult();
	}

	/**
	 * indentId -> [lineCount, totalRequested, totalApproved, totalFulfilled,
	 * belowThresholdLines].
	 */
	public Map<Integer, long[]> lineTotals(Collection<Integer> indentIds) {
		Map<Integer, long[]> out = new HashMap<>();
		if (indentIds == null || indentIds.isEmpty()) {
			return out;
		}
		List<Object[]> rows = em.createQuery("SELECT li.indentId, COUNT(li), SUM(li.requestedQty), "
				+ "SUM(COALESCE(li.approvedQty, 0)), SUM(li.fulfilledQty), "
				+ "SUM(CASE WHEN li.belowThreshold = true THEN 1 ELSE 0 END) "
				+ "FROM IndentItem li WHERE li.deleted = false AND li.indentId IN :ids GROUP BY li.indentId",
				Object[].class).setParameter("ids", indentIds).getResultList();
		for (Object[] r : rows) {
			long[] v = new long[5];
			for (int k = 0; k < 5; k++) {
				v[k] = r[k + 1] == null ? 0 : ((Number) r[k + 1]).longValue();
			}
			out.put(((Number) r[0]).intValue(), v);
		}
		return out;
	}

	/* ---------------- alertCount for a supplying store ---------------- */

	public long countToStore(Integer toFacilityId, String status) {
		return em.createQuery("SELECT COUNT(i) FROM Indent i WHERE i.deleted = false AND i.toFacilityId = :to "
				+ "AND i.status = :st", Long.class).setParameter("to", toFacilityId).setParameter("st", status)
				.getSingleResult();
	}

	public long countAlertsToStore(Integer toFacilityId, Timestamp cutoff) {
		return em.createQuery("SELECT COUNT(i) FROM Indent i WHERE i.deleted = false AND i.toFacilityId = :to "
				+ "AND i.status IN ('Submitted', 'Hold') AND i.submittedDate < :cut", Long.class)
				.setParameter("to", toFacilityId).setParameter("cut", cutoff).getSingleResult();
	}

	/** Approved / Partially Approved indents to the store with at least one line still to send. */
	public long countReadyToTransfer(Integer toFacilityId) {
		return em.createQuery("SELECT COUNT(DISTINCT i.indentId) FROM Indent i, IndentItem li "
				+ "WHERE li.indentId = i.indentId AND i.deleted = false AND li.deleted = false "
				+ "AND i.toFacilityId = :to AND i.status IN ('Approved', 'Partially Approved') "
				+ "AND li.approvedQty > 0 AND li.approvedQty > li.fulfilledQty", Long.class)
				.setParameter("to", toFacilityId).getSingleResult();
	}

	/* ------------------------------------------------------------------ */

	private String where(Criteria c, Map<String, Object> p, boolean withStatusFilter) {
		StringBuilder w = new StringBuilder(" WHERE i.deleted = false");
		if (c.scope != null) {
			String toMe = c.orToUserId == null ? "" : " OR i.toUserId = :me";
			if (c.orToUserId != null) {
				p.put("me", c.orToUserId);
			}
			if (c.scope.isEmpty()) {
				w.append(c.orToUserId == null ? " AND 1 = 0" : " AND (i.toUserId = :me)");
			} else {
				w.append(" AND (i.fromFacilityId IN :scope OR i.toFacilityId IN :scope" + toMe + ")");
				p.put("scope", c.scope);
			}
		}
		if (c.includeOwnDrafts && c.draftOwner != null) {
			w.append(" AND (i.status <> 'Draft' OR i.fromFacilityId = :own)");
			p.put("own", c.draftOwner);
		} else if (!(c.draftsOfFromStores && c.fromFacilityIn != null)) {
			w.append(" AND i.status <> 'Draft'");
		}
		if (c.fromFacilityId != null) {
			w.append(" AND i.fromFacilityId = :from");
			p.put("from", c.fromFacilityId);
		}
		if (c.toFacilityId != null) {
			w.append(" AND i.toFacilityId = :to");
			p.put("to", c.toFacilityId);
		}
		if (c.approverStores != null || c.approverUserId != null) {
			List<String> or = new ArrayList<>();
			if (c.approverStores != null && !c.approverStores.isEmpty()) {
				or.add("i.toFacilityId IN :apStores");
				p.put("apStores", c.approverStores);
			}
			if (c.approverUserId != null) {
				or.add("i.toUserId = :apUser");
				p.put("apUser", c.approverUserId);
			}
			w.append(or.isEmpty() ? " AND 1 = 0" : " AND (" + String.join(" OR ", or) + ")");
		}
		if (c.locationFromIn != null) {
			List<String> or = new ArrayList<>();
			if (!c.locationFromIn.isEmpty()) {
				or.add("i.fromFacilityId IN :locIn");
				p.put("locIn", c.locationFromIn);
			}
			if (c.orToUserId != null) {
				or.add("i.toUserId = :me");
				p.put("me", c.orToUserId);
			}
			if (c.ownFromIn != null && !c.ownFromIn.isEmpty()) {
				or.add("i.fromFacilityId IN :ownFrom");
				p.put("ownFrom", c.ownFromIn);
			}
			w.append(or.isEmpty() ? " AND 1 = 0" : " AND (" + String.join(" OR ", or) + ")");
		}
		if (c.fromFacilityIn != null) {
			if (c.fromFacilityIn.isEmpty()) {
				w.append(" AND 1 = 0");
			} else {
				w.append(" AND i.fromFacilityId IN :fromIn");
				p.put("fromIn", c.fromFacilityIn);
			}
		}
		if (c.indentType != null) {
			w.append(" AND i.indentType = :type");
			p.put("type", c.indentType);
		}
		if (withStatusFilter && c.statuses != null && !c.statuses.isEmpty()) {
			w.append(" AND i.status IN :statuses");
			p.put("statuses", c.statuses);
		}
		if (c.dateFrom != null) {
			w.append(" AND i.indentDate >= :df");
			p.put("df", c.dateFrom);
		}
		if (c.dateTo != null) {
			w.append(" AND i.indentDate <= :dt");
			p.put("dt", c.dateTo);
		}
		if (c.search != null && !c.search.isBlank()) {
			w.append(" AND LOWER(i.indentNumber) LIKE :q");
			p.put("q", "%" + c.search.trim().toLowerCase() + "%");
		}
		if (c.pendingSince != null) {
			w.append(" AND i.status IN ('Submitted', 'Hold') AND i.submittedDate < :ps");
			p.put("ps", c.pendingSince);
		}
		if (c.onlyDuplicates) {
			w.append(" AND i.possibleDuplicate = true");
		}
		return w.toString();
	}

	private static String orderBy(Sort sort, Criteria c, Map<String, Object> p) {
		switch (sort == null ? Sort.NEWEST : sort) {
		case APPROVAL:
			p.put("sortCut", c.alertCutoff == null ? new Timestamp(0) : c.alertCutoff);
			return " ORDER BY CASE WHEN i.status IN ('Submitted', 'Hold') AND i.submittedDate < :sortCut THEN 0 ELSE 1 END,"
					+ " i.submittedDate ASC, i.indentId ASC";
		case INDENT_DATE_ASC:
			return " ORDER BY i.indentDate ASC, i.indentId ASC";
		case INDENT_DATE_DESC:
			return " ORDER BY i.indentDate DESC, i.indentId DESC";
		case PENDING_ASC:
			return " ORDER BY i.submittedDate DESC, i.indentId DESC";
		case PENDING_DESC:
			return " ORDER BY i.submittedDate ASC, i.indentId ASC";
		case STATUS_ASC:
			return " ORDER BY i.status ASC, i.indentId DESC";
		case STATUS_DESC:
			return " ORDER BY i.status DESC, i.indentId DESC";
		default:
			return " ORDER BY i.indentId DESC";
		}
	}
}
