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

import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.requireStr;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * STOP-689 (S7.4), as clarified on the ticket: the receiver records short / damaged quantity
 * against the receipt (a discrepancy per transfer line, listed per transfer); the sending store
 * closes it, all at once or in parts, with type, quantity, reason, remarks and date:
 * <ul>
 * <li>WRITE_OFF: the quantity is accepted as lost; no stock moves (the sender's stock left with
 * the transfer and the receiver never took it in).</li>
 * <li>REDISPATCH: a new transfer from the sender to the receiver is created automatically for the
 * quantity, from the sender's stock, earliest expiry first; the receiver receives it as usual.</li>
 * <li>RETURN: the damaged items come back as a transfer from the receiver to the sender (In
 * Transit, nothing taken from the receiver's stock since damaged quantity never entered it); the
 * sender receives it and its stock goes up.</li>
 * </ul>
 * Status: Open, Partially Closed, Closed. Every closure is kept in t_stock_discrepancy_closure and
 * the audit log.
 */
@Service
public class StockDiscrepancyService {

	static final List<String> TYPES = List.of("WRITE_OFF", "REDISPATCH", "RETURN");

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	public StockDiscrepancyService(StockSupport support) {
		this.support = support;
	}

	/**
	 * POST inventory/discrepancy/list {direction: Sent | Incoming (default both), status, transferID}:
	 * Sent = raised against transfers my store sent (I close them); Incoming = raised by my store.
	 */
	@Transactional(readOnly = true)
	public Map<String, Object> list(StockContext ctx, JsonObject body) {
		requireTables();
		if (ctx.storeId == null) {
			throw StockException.invalid("A store is needed to list discrepancies");
		}
		String direction = str(body, "direction");
		String status = str(body, "status");
		Integer transferId = integer(body, "transferID");
		StringBuilder where = new StringBuilder(" WHERE ");
		if ("Sent".equalsIgnoreCase(direction)) {
			where.append("d.SenderFacilityID = :s");
		} else if ("Incoming".equalsIgnoreCase(direction)) {
			where.append("d.ReceiverFacilityID = :s");
		} else {
			where.append("(d.SenderFacilityID = :s OR d.ReceiverFacilityID = :s)");
		}
		if (status != null && !status.isBlank()) {
			where.append(" AND d.Status = :st");
		}
		if (transferId != null) {
			where.append(" AND d.TransferID = :t");
		}
		Query q = em.createNativeQuery("SELECT d.DiscrepancyID, d.TransferID, m.MovementNumber, m.MovementDate, "
				+ "d.ReceiptID, r.MovementNumber, d.SenderFacilityID, sf.FacilityName, d.ReceiverFacilityID, rf.FacilityName, "
				+ "d.ItemID, TRIM(i.ItemName), d.BatchNo, d.ShortQty, d.DamagedQty, COALESCE(d.ClosedQty, 0), d.Reason, "
				+ "d.Remarks, d.Status, d.CreatedBy, d.CreatedDate, DATEDIFF(CURDATE(), DATE(d.CreatedDate)) "
				+ "FROM t_stock_discrepancy d LEFT JOIN t_inventory_movement m ON m.MovementID = d.TransferID "
				+ "LEFT JOIN t_inventory_movement r ON r.MovementID = d.ReceiptID "
				+ "LEFT JOIN m_facility sf ON sf.FacilityID = d.SenderFacilityID "
				+ "LEFT JOIN m_facility rf ON rf.FacilityID = d.ReceiverFacilityID "
				+ "LEFT JOIN m_item i ON i.ItemID = d.ItemID" + where
				+ " ORDER BY CASE WHEN d.Status = 'Closed' THEN 1 ELSE 0 END, d.CreatedDate DESC, d.DiscrepancyID DESC")
				.setParameter("s", ctx.storeId);
		if (status != null && !status.isBlank()) {
			q.setParameter("st", status.trim());
		}
		if (transferId != null) {
			q.setParameter("t", transferId);
		}
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object o : q.getResultList()) {
			Object[] a = (Object[]) o;
			int shortQty = toIntOrZero(a[13]);
			int damaged = toIntOrZero(a[14]);
			int closed = toIntOrZero(a[15]);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("discrepancyID", toInt(a[0]));
			m.put("transferID", toInt(a[1]));
			m.put("transferNo", a[2]);
			m.put("transferDate", StockSupport.dateStr(a[3]));
			m.put("receiptID", toInt(a[4]));
			m.put("receiptNo", a[5]);
			m.put("senderStoreID", toInt(a[6]));
			m.put("senderStoreName", a[7]);
			m.put("receiverStoreID", toInt(a[8]));
			m.put("receiverStoreName", a[9]);
			m.put("itemID", toInt(a[10]));
			m.put("itemName", a[11]);
			m.put("batchNo", a[12]);
			m.put("shortQty", shortQty);
			m.put("damagedQty", damaged);
			m.put("closedQty", closed);
			m.put("openQty", Math.max(0, shortQty + damaged - closed));
			m.put("reason", a[16]);
			m.put("remarks", a[17]);
			m.put("status", a[18]);
			m.put("raisedBy", a[19]);
			m.put("raisedDate", StockSupport.timestampStr(a[20]));
			int age = toIntOrZero(a[21]);
			m.put("ageDays", age);
			m.put("overdue", !"Closed".equals(a[18]) && age > 7);
			m.put("canClose", Objects.equals(toInt(a[6]), ctx.storeId) && !"Closed".equals(a[18]));
			m.put("closures", closures(toInt(a[0])));
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("storeID", ctx.storeId);
		res.put("rows", rows);
		return res;
	}

	/**
	 * POST inventory/discrepancy/close {discrepancyID, closureType: WRITE_OFF | REDISPATCH | RETURN,
	 * quantity, reason, remarks, closureDate}: by the sending store.
	 */
	@Transactional
	public Map<String, Object> close(StockContext ctx, JsonObject body) {
		requireTables();
		Integer id = requireInt(body, "discrepancyID");
		String type = requireStr(body, "closureType").trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
		if ("WRITEOFF".equals(type)) {
			type = "WRITE_OFF";
		}
		if ("RE_DISPATCH".equals(type)) {
			type = "REDISPATCH";
		}
		if (!TYPES.contains(type)) {
			throw StockException.invalid("closureType must be Write-off, Re-dispatch or Return");
		}
		int qty = requireInt(body, "quantity");
		String reason = requireStr(body, "reason").trim();
		String remarks = str(body, "remarks");
		Date closureDate = StockSupport.date(body, "closureDate");
		if (closureDate == null) {
			closureDate = Date.valueOf(LocalDate.now());
		}
		StockSupport.notFuture(closureDate, "closureDate");

		@SuppressWarnings("unchecked")
		List<Object[]> found = em.createNativeQuery("SELECT d.DiscrepancyID, d.TransferID, d.SenderFacilityID, "
				+ "d.ReceiverFacilityID, d.ItemID, d.BatchNo, d.ShortQty, d.DamagedQty, COALESCE(d.ClosedQty, 0), d.Status, "
				+ "d.TransferLineID FROM t_stock_discrepancy d WHERE d.DiscrepancyID = :id FOR UPDATE")
				.setParameter("id", id).getResultList();
		if (found.isEmpty()) {
			throw StockException.invalid("Discrepancy " + id + " was not found");
		}
		Object[] d = found.get(0);
		Integer sender = toInt(d[2]);
		Integer receiver = toInt(d[3]);
		Integer itemId = toInt(d[4]);
		String batchNo = (String) d[5];
		int shortQty = toIntOrZero(d[6]);
		int damaged = toIntOrZero(d[7]);
		int closed = toIntOrZero(d[8]);
		if (!Objects.equals(sender, ctx.storeId)) {
			throw StockException.forbidden("Only the store that sent the transfer can close this discrepancy");
		}
		if ("Closed".equals(d[9])) {
			throw StockException.invalid("Discrepancy " + id + " is already closed");
		}
		int open = shortQty + damaged - closed;
		if (qty <= 0 || qty > open) {
			throw StockException.invalid("Quantity must be between 1 and the open quantity (" + open + ")");
		}
		if ("RETURN".equals(type)) {
			int returned = ((Number) em.createNativeQuery("SELECT COALESCE(SUM(Quantity), 0) FROM "
					+ "t_stock_discrepancy_closure WHERE DiscrepancyID = :id AND ClosureType = 'RETURN'")
					.setParameter("id", id).getSingleResult()).intValue();
			if (qty > damaged - returned) {
				throw StockException.invalid("Only damaged quantity can be returned: " + Math.max(0, damaged - returned)
						+ " left (short quantity never reached the receiver)");
			}
		}

		Integer movementId = null;
		String movementNo = null;
		if ("REDISPATCH".equals(type)) {
			Object[] mv = redispatch(ctx, id, toInt(d[1]), receiver, itemId, qty, reason);
			movementId = toInt(mv[0]);
			movementNo = (String) mv[1];
		} else if ("RETURN".equals(type)) {
			Object[] mv = returnTransfer(ctx, id, toInt(d[1]), toInt(d[10]), receiver, sender, itemId, batchNo, qty, reason);
			movementId = toInt(mv[0]);
			movementNo = (String) mv[1];
		}

		em.createNativeQuery("INSERT INTO t_stock_discrepancy_closure (DiscrepancyID, ClosureType, Quantity, Reason, "
				+ "Remarks, ClosureDate, MovementID, CreatedBy) VALUES (:d, :t, :q, :r, :rem, :cd, :m, :u)")
				.setParameter("d", id).setParameter("t", type).setParameter("q", qty).setParameter("r", reason)
				.setParameter("rem", remarks).setParameter("cd", closureDate).setParameter("m", movementId)
				.setParameter("u", ctx.userName).executeUpdate();
		int nowClosed = closed + qty;
		String status = nowClosed >= shortQty + damaged ? "Closed" : "Partially Closed";
		em.createNativeQuery("UPDATE t_stock_discrepancy SET ClosedQty = :c, Status = :s, ClosedBy = :u, "
				+ "ClosedDate = :cd WHERE DiscrepancyID = :id").setParameter("c", nowClosed).setParameter("s", status)
				.setParameter("u", ctx.userName).setParameter("cd", closureDate).setParameter("id", id).executeUpdate();
		support.audit(ctx, "STOCK_DISCREPANCY", id, "CLOSE_" + type, (String) d[9],
				status + ": " + type + " " + qty + (movementNo == null ? "" : " (" + movementNo + ")") + " - " + reason);

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("discrepancyID", id);
		m.put("closureType", type);
		m.put("quantity", qty);
		m.put("status", status);
		m.put("openQty", shortQty + damaged - nowClosed);
		m.put("transferID", movementId);
		m.put("transferNo", movementNo);
		return m;
	}

	/** Re-dispatch: a new In Transit transfer sender -> receiver, sender's stock earliest expiry first. */
	private Object[] redispatch(StockContext ctx, Integer discrepancyId, Integer originalTransfer, Integer receiver,
			Integer itemId, int qty, String reason) {
		List<Object[]> batches = support.batches(ctx.storeId, itemId);
		int available = 0;
		for (Object[] b : batches) {
			available += toIntOrZero(b[2]);
		}
		if (available < qty) {
			throw StockException.invalid("Not enough stock to re-dispatch: " + available + " in your store, " + qty
					+ " needed");
		}
		String number = support.nextNumber("TRF", ctx);
		Integer transferId = insertTransfer(number, "Re-dispatch of discrepancy " + discrepancyId, ctx.storeId, receiver,
				originalTransfer, reason, ctx.userName);
		int remaining = qty;
		for (Object[] b : batches) {
			if (remaining == 0) {
				break;
			}
			String batch = (String) b[0];
			int use = Math.min(remaining, toIntOrZero(b[2]));
			if (use <= 0) {
				continue;
			}
			StockSupport.Taken tk = support.takeStock(ctx.storeId, itemId, batch, use, "Re-dispatch");
			insertLine(transferId, itemId, batch, tk.expiryDate, use, tk.unitCost, "Re-dispatch");
			support.ledger(ctx.storeId, itemId, batch, tk.expiryDate, "TRANSFER_OUT", 0, use, tk.unitCost, "TRANSFER",
					transferId, number, ctx.userName);
			remaining -= use;
		}
		support.audit(ctx, "INVENTORY_MOVEMENT", transferId, "SAVE", null, "In Transit (re-dispatch)");
		return new Object[] { transferId, number };
	}

	/**
	 * Return: an In Transit transfer receiver -> sender with the damaged quantity of the original
	 * batch. Nothing is taken from the receiver's stock (damaged quantity never entered it).
	 */
	private Object[] returnTransfer(StockContext ctx, Integer discrepancyId, Integer originalTransfer, Integer lineId,
			Integer receiver, Integer sender, Integer itemId, String batchNo, int qty, String reason) {
		@SuppressWarnings("unchecked")
		List<Object[]> line = em.createNativeQuery("SELECT ExpiryDate, UnitCost FROM t_inventory_movement_line "
				+ "WHERE MovementLineID = :l").setParameter("l", lineId).getResultList();
		Date expiry = line.isEmpty() ? null : StockSupport.toDate(line.get(0)[0]);
		BigDecimal cost = line.isEmpty() || line.get(0)[1] == null ? null : new BigDecimal(line.get(0)[1].toString());
		String number = support.nextNumber("TRF", ctx);
		Integer transferId = insertTransfer(number, "Return of discrepancy " + discrepancyId, receiver, sender,
				originalTransfer, reason, ctx.userName);
		insertLine(transferId, itemId, batchNo, expiry, qty, cost, "Return of damaged items");
		support.audit(ctx, "INVENTORY_MOVEMENT", transferId, "SAVE", null, "In Transit (return)");
		return new Object[] { transferId, number };
	}

	private Integer insertTransfer(String number, String reference, Integer from, Integer to, Integer originalTransfer,
			String remarks, String user) {
		Object itemClass = em.createNativeQuery("SELECT ItemClass FROM t_inventory_movement WHERE MovementID = :t")
				.setParameter("t", originalTransfer).getResultList().stream().findFirst().orElse(null);
		em.createNativeQuery("INSERT INTO t_inventory_movement (MovementNumber, MovementType, MovementDate, "
				+ "ReferenceNumber, FromFacilityID, ToFacilityID, Status, Remarks, CreatedBy, Deleted, ItemClass) "
				+ "VALUES (:n, 'TRANSFER', CURDATE(), :r, :f, :t, 'In Transit', :rem, :u, 0, :ic)").setParameter("n", number)
				.setParameter("r", reference).setParameter("f", from).setParameter("t", to).setParameter("rem", remarks)
				.setParameter("u", user).setParameter("ic", itemClass).executeUpdate();
		return support.lastInsertId();
	}

	private void insertLine(Integer transferId, Integer itemId, String batchNo, Date expiry, int qty, BigDecimal cost,
			String remarks) {
		em.createNativeQuery("INSERT INTO t_inventory_movement_line (MovementID, ItemID, BatchNo, ExpiryDate, "
				+ "TransferredQuantity, UnitCost, Remarks, Deleted) VALUES (:m, :i, :b, :e, :q, :c, :rem, 0)")
				.setParameter("m", transferId).setParameter("i", itemId).setParameter("b", batchNo)
				.setParameter("e", expiry).setParameter("q", qty)
				.setParameter("c", cost == null ? null : cost.setScale(2, RoundingMode.HALF_UP))
				.setParameter("rem", remarks).executeUpdate();
	}

	private List<Map<String, Object>> closures(Integer discrepancyId) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT c.ClosureType, c.Quantity, c.Reason, c.Remarks, c.ClosureDate, "
				+ "c.MovementID, m.MovementNumber, m.Status, c.CreatedBy FROM t_stock_discrepancy_closure c "
				+ "LEFT JOIN t_inventory_movement m ON m.MovementID = c.MovementID WHERE c.DiscrepancyID = :d "
				+ "ORDER BY c.ClosureID").setParameter("d", discrepancyId).getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("closureType", r[0]);
			m.put("quantity", toIntOrZero(r[1]));
			m.put("reason", r[2]);
			m.put("remarks", r[3]);
			m.put("closureDate", StockSupport.dateStr(r[4]));
			m.put("transferID", toInt(r[5]));
			m.put("transferNo", r[6]);
			m.put("transferStatus", r[7]);
			m.put("closedBy", r[8]);
			out.add(m);
		}
		return out;
	}

	private void requireTables() {
		Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = "
				+ "DATABASE() AND TABLE_NAME = 't_stock_discrepancy_closure'").getSingleResult();
		if (n.intValue() == 0) {
			throw StockException.invalid("Closing discrepancies needs db/stock_discrepancy_closure.sql (AMRIT-DB migration)");
		}
	}
}
