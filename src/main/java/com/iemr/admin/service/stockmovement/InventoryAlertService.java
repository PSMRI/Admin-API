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
package com.iemr.admin.service.stockmovement;

import static com.iemr.admin.service.stockmovement.StockSupport.toInt;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * STOP-690 (S7.5), as clarified on the ticket: when a transfer is not fully received within 7
 * days (fixed; status In Transit or Partially Received) an in-app alert goes, once, to the
 * Inventory users of the sending store, the receiving store and the receiving store's parent
 * (the receiving level's admin). Open discrepancies older than 7 days alert the sending store the
 * same way (S7.4 closing limit). Alerts are made by a daily job and also on each list / count call,
 * so they appear even on a day the job did not run. Each user marks alerts read for themselves.
 */
@Service
public class InventoryAlertService {

	public static final int DAYS = 7;
	private static final Logger log = LoggerFactory.getLogger(InventoryAlertService.class);

	@PersistenceContext
	private EntityManager em;

	/** Daily; time from inventory.alert.cron (default 01:30 server time). */
	@Scheduled(cron = "${inventory.alert.cron:0 30 1 * * *}")
	@Transactional
	public void daily() {
		try {
			if (tablesReady()) {
				log.info("Inventory alerts created: {}", generate());
			}
		} catch (RuntimeException e) {
			log.error("Inventory alert job failed", e);
		}
	}

	/** Creates the missing alerts; returns how many were created. Safe to call any number of times. */
	@Transactional
	public int generate() {
		String overdue = "FROM t_inventory_movement m JOIN m_facility sf ON sf.FacilityID = m.FromFacilityID "
				+ "JOIN m_facility rf ON rf.FacilityID = m.ToFacilityID WHERE m.MovementType = 'TRANSFER' "
				+ "AND m.Status IN ('In Transit', 'Partially Received') AND (m.Deleted IS NULL OR m.Deleted = 0) "
				+ "AND m.MovementDate <= DATE_SUB(CURDATE(), INTERVAL " + DAYS + " DAY)";
		String msg = "CONCAT('Transfer ', m.MovementNumber, ' from ', sf.FacilityName, ' to ', rf.FacilityName, "
				+ "' dated ', DATE_FORMAT(m.MovementDate, '%d-%m-%Y'), ' is not received in " + DAYS + " days (', m.Status, ')')";
		String insert = "INSERT IGNORE INTO t_inventory_alert (AlertType, ReferenceID, ReferenceNo, FacilityID, Message, "
				+ "DueSince) SELECT 'TRANSFER_NOT_RECEIVED', m.MovementID, m.MovementNumber, ";
		String due = ", " + msg + ", DATE_ADD(m.MovementDate, INTERVAL " + DAYS + " DAY) ";
		int n = em.createNativeQuery(insert + "m.FromFacilityID" + due + overdue).executeUpdate();
		n += em.createNativeQuery(insert + "m.ToFacilityID" + due + overdue).executeUpdate();
		n += em.createNativeQuery(insert + "rf.ParentFacilityID" + due + overdue
				+ " AND rf.ParentFacilityID IS NOT NULL AND rf.ParentFacilityID <> m.FromFacilityID").executeUpdate();
		if (exists("t_stock_discrepancy")) {
			n += em.createNativeQuery("INSERT IGNORE INTO t_inventory_alert (AlertType, ReferenceID, ReferenceNo, FacilityID, "
					+ "Message, DueSince) SELECT 'DISCREPANCY_OPEN', d.DiscrepancyID, m.MovementNumber, d.SenderFacilityID, "
					+ "CONCAT('Discrepancy on transfer ', COALESCE(m.MovementNumber, d.TransferID), ' (', TRIM(i.ItemName), "
					+ "', reported by ', rf.FacilityName, ') is not closed in " + DAYS + " days'), "
					+ "DATE_ADD(DATE(d.CreatedDate), INTERVAL " + DAYS + " DAY) FROM t_stock_discrepancy d "
					+ "LEFT JOIN t_inventory_movement m ON m.MovementID = d.TransferID "
					+ "LEFT JOIN m_item i ON i.ItemID = d.ItemID LEFT JOIN m_facility rf ON rf.FacilityID = d.ReceiverFacilityID "
					+ "WHERE d.Status <> 'Closed' AND DATE(d.CreatedDate) <= DATE_SUB(CURDATE(), INTERVAL " + DAYS + " DAY)")
					.executeUpdate();
		}
		return n;
	}

	/** POST inventory/alert/list {unreadOnly}: alerts of the user's store, newest first. */
	@Transactional
	public Map<String, Object> list(StockContext ctx, JsonObject body) {
		requireReady();
		requireStore(ctx);
		generate();
		boolean unreadOnly = body != null && body.has("unreadOnly") && !body.get("unreadOnly").isJsonNull()
				&& body.get("unreadOnly").getAsBoolean();
		Query q = em.createNativeQuery("SELECT a.AlertID, a.AlertType, a.ReferenceID, a.ReferenceNo, a.Message, a.DueSince, "
				+ "a.CreatedDate, r.ReadDate, CASE a.AlertType WHEN 'TRANSFER_NOT_RECEIVED' THEN m.Status ELSE d.Status END "
				+ "FROM t_inventory_alert a LEFT JOIN t_inventory_alert_read r ON r.AlertID = a.AlertID AND r.UserID = :u "
				+ "LEFT JOIN t_inventory_movement m ON a.AlertType = 'TRANSFER_NOT_RECEIVED' AND m.MovementID = a.ReferenceID "
				+ (exists("t_stock_discrepancy")
						? "LEFT JOIN t_stock_discrepancy d ON a.AlertType = 'DISCREPANCY_OPEN' AND d.DiscrepancyID = a.ReferenceID "
						: "LEFT JOIN (SELECT NULL AS Status) d ON 1 = 0 ")
				+ "WHERE a.FacilityID = :s" + (unreadOnly ? " AND r.AlertID IS NULL" : "")
				+ " ORDER BY a.CreatedDate DESC, a.AlertID DESC").setParameter("u", ctx.userId).setParameter("s", ctx.storeId);
		q.setMaxResults(500);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object o : q.getResultList()) {
			Object[] a = (Object[]) o;
			String current = (String) a[8];
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("alertID", toInt(a[0]));
			m.put("alertType", a[1]);
			m.put("referenceID", toInt(a[2]));
			m.put("referenceNo", a[3]);
			m.put("message", a[4]);
			m.put("dueSince", StockSupport.dateStr(a[5]));
			m.put("createdDate", StockSupport.timestampStr(a[6]));
			m.put("read", a[7] != null);
			m.put("currentStatus", current);
			m.put("resolved", "Received".equals(current) || "Closed".equals(current) || "Cancelled".equals(current));
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("storeID", ctx.storeId);
		res.put("unread", unread(ctx));
		res.put("rows", rows);
		return res;
	}

	/** POST inventory/alert/count: unread alerts of the user's store (for the bell). */
	@Transactional
	public Map<String, Object> count(StockContext ctx, JsonObject body) {
		Map<String, Object> res = new LinkedHashMap<>();
		if (!tablesReady() || ctx.storeId == null) {
			res.put("unread", 0);
			return res;
		}
		generate();
		res.put("unread", unread(ctx));
		return res;
	}

	/** POST inventory/alert/read {alertIDs: [..]} or {all: true}: marks them read for this user. */
	@Transactional
	public Map<String, Object> markRead(StockContext ctx, JsonObject body) {
		requireReady();
		requireStore(ctx);
		boolean all = body != null && body.has("all") && !body.get("all").isJsonNull() && body.get("all").getAsBoolean();
		int n;
		String base = "INSERT IGNORE INTO t_inventory_alert_read (AlertID, UserID) SELECT a.AlertID, :u FROM "
				+ "t_inventory_alert a WHERE a.FacilityID = :s";
		if (all) {
			n = em.createNativeQuery(base).setParameter("u", ctx.userId).setParameter("s", ctx.storeId).executeUpdate();
		} else {
			JsonArray ids = body != null && body.has("alertIDs") && body.get("alertIDs").isJsonArray()
					? body.getAsJsonArray("alertIDs") : null;
			List<Integer> list = new ArrayList<>();
			for (int i = 0; ids != null && i < ids.size(); i++) {
				list.add(ids.get(i).getAsInt());
			}
			if (list.isEmpty()) {
				throw StockException.invalid("alertIDs or all:true is required");
			}
			n = em.createNativeQuery(base + " AND a.AlertID IN (:ids)").setParameter("u", ctx.userId)
					.setParameter("s", ctx.storeId).setParameter("ids", list).executeUpdate();
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("marked", n);
		res.put("unread", unread(ctx));
		return res;
	}

	private int unread(StockContext ctx) {
		return ((Number) em.createNativeQuery("SELECT COUNT(*) FROM t_inventory_alert a LEFT JOIN t_inventory_alert_read r "
				+ "ON r.AlertID = a.AlertID AND r.UserID = :u WHERE a.FacilityID = :s AND r.AlertID IS NULL")
				.setParameter("u", ctx.userId).setParameter("s", ctx.storeId).getSingleResult()).intValue();
	}

	private void requireStore(StockContext ctx) {
		if (ctx.storeId == null) {
			throw StockException.invalid("A store is needed to see alerts");
		}
	}

	private void requireReady() {
		if (!tablesReady()) {
			throw StockException.invalid("Inventory alerts need db/inventory_alert.sql (AMRIT-DB migration)");
		}
	}

	private boolean tablesReady() {
		return exists("t_inventory_alert") && exists("t_inventory_alert_read");
	}

	private boolean exists(String table) {
		return ((Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() "
				+ "AND TABLE_NAME = :t").setParameter("t", table).getSingleResult()).intValue() > 0;
	}
}
