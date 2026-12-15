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

import static com.iemr.admin.service.stockmovement.StockSupport.array;
import static com.iemr.admin.service.stockmovement.StockSupport.date;
import static com.iemr.admin.service.stockmovement.StockSupport.dateStr;
import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.money;
import static com.iemr.admin.service.stockmovement.StockSupport.normStatus;
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.toDate;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * 3.5 Physical Stock Entry against Receipt (RC1 - RC5). Only the actual quantity
 * enters the receiver's stock; short and damaged quantities become a discrepancy
 * for the sender. A receipt line settles its transfer line; the transfer is
 * Partially Received until every line is settled.
 */
@Service
public class StockReceiptService {

	private static final Set<String> REASONS = Set.of("Short received", "Damaged in transit", "Expired",
			"Wrong item", "Other");
	private static final long RECEIPT_UPLOAD_MAX = 10L * 1024 * 1024;

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;
	private final StockDocumentService documents;

	public StockReceiptService(StockSupport support, StockDocumentService documents) {
		this.support = support;
		this.documents = documents;
	}

	/* RC1 inventory/receipt/getPendingTransfers: In Transit / Partially Received transfers to my store */
	@Transactional(readOnly = true)
	public List<Map<String, Object>> getPendingTransfers(StockContext ctx) {
		requireReceiver(ctx);
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT m.MovementID, m.MovementNumber, m.MovementDate, "
				+ "m.FromFacilityID, m.Status FROM t_inventory_movement m WHERE m.MovementType = 'TRANSFER' "
				+ "AND m.Deleted = 0 AND m.ToFacilityID = :store "
				+ "AND REPLACE(REPLACE(UPPER(m.Status), ' ', '_'), '-', '_') IN ('IN_TRANSIT', 'PARTIALLY_RECEIVED') "
				+ "ORDER BY m.MovementDate, m.MovementID").setParameter("store", ctx.storeId).getResultList();
		Set<Integer> from = new HashSet<>();
		rows.forEach(r -> from.add(toInt(r[3])));
		Map<Integer, String[]> stores = support.storeLocations(from);
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object[] r : rows) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("transferID", toInt(r[0]));
			m.put("transferNo", r[1]);
			m.put("transferDate", dateStr(r[2]));
			m.put("fromStoreID", toInt(r[3]));
			String[] s = stores.get(toInt(r[3]));
			m.put("fromStoreName", s == null ? null : s[0]);
			m.put("status", r[4]);
			out.add(m);
		}
		return out;
	}

	/* RC2 inventory/receipt/getTransferLines */
	@Transactional(readOnly = true)
	public Map<String, Object> getTransferLines(StockContext ctx, JsonObject body) {
		requireReceiver(ctx);
		Integer transferId = requireInt(body, "transferID");
		Object[] t = transfer(transferId, false);
		requireAddressedToMe(ctx, t);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("transferID", transferId);
		m.put("transferNo", t[1]);
		m.put("transferDate", dateStr(t[2]));
		m.put("receivingStoreName", ctx.storeName);
		m.put("receivedBy", ctx.userFullName == null ? ctx.userName : ctx.userFullName);
		boolean showPrice = ctx.canViewPrice && ctx.isLevel(StockContext.NATIONAL);
		List<Map<String, Object>> items = new ArrayList<>();
		for (Object[] l : lines(transferId)) {
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("transferItemID", toInt(l[0]));
			x.put("itemID", toInt(l[1]));
			x.put("itemName", l[2]);
			x.put("batchNo", l[3]);
			x.put("expiryDate", dateStr(l[4]));
			x.put("transferredQty", toIntOrZero(l[5]));
			x.put("pendingQty", toIntOrZero(l[7]) > 0 ? 0 : toIntOrZero(l[5]));
			if (showPrice) {
				x.put("unitPrice", money(l[6]));
			}
			items.add(x);
		}
		m.put("items", items);
		return m;
	}

	/* RC3 inventory/receipt/save */
	@Transactional
	public Map<String, Object> saveReceipt(StockContext ctx, JsonObject body) {
		requireReceiver(ctx);
		Integer transferId = requireInt(body, "transferID");
		Object[] t = transfer(transferId, true);
		requireAddressedToMe(ctx, t);
		String status = normStatus((String) t[6]);
		if (!status.equals("IN_TRANSIT") && !status.equals("PARTIALLY_RECEIVED")) {
			throw StockException.invalid("Transfer " + t[1] + " is " + t[6] + " and has nothing pending");
		}
		Date receiptDate = date(body, "receiptDate");
		if (receiptDate == null) {
			throw StockException.invalid("receiptDate is mandatory");
		}
		StockSupport.notFuture(receiptDate, "receiptDate");
		if (receiptDate.before(toDate(t[2]))) {
			throw StockException.invalid("receiptDate cannot be before the transfer date " + dateStr(t[2]));
		}
		String entryMethod = str(body, "entryMethod") == null ? "Manual" : str(body, "entryMethod");
		Integer documentId = integer(body, "documentID");
		if (entryMethod.equalsIgnoreCase("Upload")) {
			entryMethod = "Upload";
			support.requireLevel(ctx, "receive through document upload", StockContext.STATE);
			StockDocumentService.StoredDocument d = documentId == null ? null : documents.load(documentId);
			if (d == null || !StockDocumentService.RECEIPT_UPLOAD.equals(d.docType) || !transferId.equals(d.refId)
					|| !ctx.storeId.equals(d.facilityId)) {
				throw StockException.invalid("documentID must be a receipt document uploaded for this transfer");
			}
		} else if (entryMethod.equalsIgnoreCase("Manual")) {
			entryMethod = "Manual";
			documentId = null;
		} else {
			throw StockException.invalid("entryMethod must be Manual or Upload");
		}

		Map<Integer, Object[]> pending = new HashMap<>();
		for (Object[] l : lines(transferId)) {
			if (toIntOrZero(l[7]) == 0) {
				pending.put(toInt(l[0]), l);
			}
		}
		List<JsonObject> items = array(body, "items");
		if (items.isEmpty()) {
			throw StockException.invalid("At least one item line is required");
		}
		Set<Integer> seen = new HashSet<>();
		for (JsonObject i : items) {
			Integer lineId = requireInt(i, "transferItemID");
			Object[] l = pending.get(lineId);
			if (l == null) {
				throw StockException.invalid("Transfer line " + lineId + " is not pending on transfer " + t[1]);
			}
			if (!seen.add(lineId)) {
				throw StockException.invalid("Transfer line " + lineId + " is sent more than once");
			}
			int transferred = toIntOrZero(l[5]);
			int actual = requireInt(i, "actualQty");
			int damaged = integer(i, "damagedQty") == null ? 0 : integer(i, "damagedQty");
			if (actual < 0 || damaged < 0) {
				throw StockException.invalid("actualQty and damagedQty cannot be negative for " + l[2]);
			}
			if (actual + damaged > transferred) {
				throw StockException.invalid("Actual + damaged quantity exceeds the transferred quantity (" + transferred
						+ ") for " + l[2] + " batch " + l[3]);
			}
			String reason = str(i, "reason");
			if (actual < transferred) {
				if (reason == null) {
					throw StockException.invalid("reason is mandatory when actualQty is less than transferredQty for "
							+ l[2]);
				}
				if (!REASONS.contains(reason)) {
					throw StockException.invalid("reason must be one of " + REASONS);
				}
			}
			if (damaged > 0 && str(i, "damageRemarks") == null) {
				throw StockException.invalid("damageRemarks is mandatory when damagedQty is more than zero for " + l[2]);
			}
		}

		String number = support.nextNumber("RCP", ctx);
		em.createNativeQuery("INSERT INTO t_inventory_movement (MovementNumber, MovementType, MovementDate, "
				+ "ReferenceNumber, FromFacilityID, ToFacilityID, AgainstMovementID, Status, CreatedBy, Deleted, "
				+ "EntryMethod, DocumentID) VALUES (:n, 'RECEIPT', :d, :r, :f, :t, :a, 'Received', :u, 0, :em, :doc)")
				.setParameter("n", number).setParameter("d", receiptDate).setParameter("r", t[1])
				.setParameter("f", toInt(t[4])).setParameter("t", ctx.storeId).setParameter("a", transferId)
				.setParameter("u", ctx.userName).setParameter("em", entryMethod).setParameter("doc", documentId)
				.executeUpdate();
		Integer receiptId = support.lastInsertId();

		List<Integer> discrepancyIds = new ArrayList<>();
		for (JsonObject i : items) {
			Object[] l = pending.get(requireInt(i, "transferItemID"));
			Integer lineId = toInt(l[0]);
			Integer itemId = toInt(l[1]);
			String batchNo = (String) l[3];
			Date expiry = toDate(l[4]);
			int transferred = toIntOrZero(l[5]);
			BigDecimal unitCost = l[6] == null ? null : new BigDecimal(l[6].toString());
			int actual = requireInt(i, "actualQty");
			int damaged = integer(i, "damagedQty") == null ? 0 : integer(i, "damagedQty");
			String reason = actual < transferred ? str(i, "reason") : null;
			em.createNativeQuery("INSERT INTO t_inventory_movement_line (MovementID, AgainstMovementLineID, ItemID, "
					+ "BatchNo, ExpiryDate, TransferredQuantity, ActualQuantity, DamagedQuantity, UnitCost, Remarks, "
					+ "DiscrepancyReason, Deleted) VALUES (:m, :al, :i, :b, :e, :tq, :aq, :dq, :c, :rem, :rs, 0)")
					.setParameter("m", receiptId).setParameter("al", lineId).setParameter("i", itemId)
					.setParameter("b", batchNo).setParameter("e", expiry).setParameter("tq", transferred)
					.setParameter("aq", actual).setParameter("dq", damaged).setParameter("c", l[6])
					.setParameter("rem", str(i, "damageRemarks")).setParameter("rs", reason).executeUpdate();
			if (actual > 0) {
				support.addStock(ctx.storeId, itemId, batchNo, expiry, actual, unitCost, "physicalReceipt", receiptId,
						ctx.userName);
				support.ledger(ctx.storeId, itemId, batchNo, expiry, "RECEIPT_IN", actual, 0, unitCost, "RECEIPT",
						receiptId, number, ctx.userName);
			}
			if (actual < transferred) {
				em.createNativeQuery("INSERT INTO t_stock_discrepancy (TransferID, TransferLineID, ReceiptID, "
						+ "SenderFacilityID, ReceiverFacilityID, ItemID, BatchNo, ShortQty, DamagedQty, Reason, Remarks, "
						+ "Status, CreatedBy) VALUES (:t, :l, :r, :s, :rv, :i, :b, :sq, :dq, :rs, :rem, 'Open', :u)")
						.setParameter("t", transferId).setParameter("l", lineId).setParameter("r", receiptId)
						.setParameter("s", toInt(t[4])).setParameter("rv", ctx.storeId).setParameter("i", itemId)
						.setParameter("b", batchNo).setParameter("sq", transferred - actual - damaged)
						.setParameter("dq", damaged).setParameter("rs", reason)
						.setParameter("rem", str(i, "damageRemarks")).setParameter("u", ctx.userName).executeUpdate();
				discrepancyIds.add(support.lastInsertId());
			}
		}

		int stillPending = pending.size() - items.size();
		String newStatus = stillPending == 0 ? "Received" : "Partially Received";
		em.createNativeQuery("UPDATE t_inventory_movement SET Status = :s WHERE MovementID = :id")
				.setParameter("s", newStatus).setParameter("id", transferId).executeUpdate();
		support.audit(ctx, "INVENTORY_MOVEMENT", transferId, "RECEIVED", (String) t[6], newStatus);
		support.audit(ctx, "INVENTORY_MOVEMENT", receiptId, "SAVE", null, "Received");

		Map<String, Object> m = new LinkedHashMap<>();
		m.put("receiptID", receiptId);
		m.put("receiptNo", number);
		m.put("transferStatus", newStatus);
		m.put("discrepancyIDs", discrepancyIds);
		return m;
	}

	/* RC4 inventory/receipt/downloadTemplate: .xlsx prefilled with the pending lines */
	@Transactional(readOnly = true)
	public byte[] downloadTemplate(StockContext ctx, JsonObject body) {
		requireReceiver(ctx);
		Integer transferId = requireInt(body, "transferID");
		Object[] t = transfer(transferId, false);
		requireAddressedToMe(ctx, t);
		try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Sheet sheet = wb.createSheet("Receipt " + String.valueOf(t[1]).replace('/', '-'));
			String[] headers = { "Transfer Item ID", "Item", "Batch", "Expiry Date", "Transferred Qty", "Actual Qty",
					"Damaged Qty", "Reason", "Remarks" };
			Row h = sheet.createRow(0);
			for (int c = 0; c < headers.length; c++) {
				h.createCell(c).setCellValue(headers[c]);
			}
			int r = 1;
			for (Object[] l : lines(transferId)) {
				if (toIntOrZero(l[7]) > 0) {
					continue;
				}
				Row row = sheet.createRow(r++);
				row.createCell(0).setCellValue(toInt(l[0]));
				row.createCell(1).setCellValue(l[2] == null ? "" : l[2].toString());
				row.createCell(2).setCellValue(l[3] == null ? "" : l[3].toString());
				row.createCell(3).setCellValue(l[4] == null ? "" : dateStr(l[4]));
				row.createCell(4).setCellValue(toIntOrZero(l[5]));
				row.createCell(5).setCellValue(toIntOrZero(l[5]));
				row.createCell(6).setCellValue(0);
			}
			for (int c = 0; c < headers.length; c++) {
				sheet.autoSizeColumn(c);
			}
			wb.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw StockException.invalid("The template could not be created");
		}
	}

	/*
	 * RC5 inventory/receipt/uploadDocument (State level only). Excel rows are matched to
	 * the transfer's pending lines; nothing is saved to stock until RC3.
	 */
	@Transactional
	public Map<String, Object> uploadDocument(StockContext ctx, Integer transferId, MultipartFile file) {
		requireReceiver(ctx);
		support.requireLevel(ctx, "upload a receipt document", StockContext.STATE);
		if (transferId == null) {
			throw StockException.invalid("transferID is mandatory");
		}
		Object[] t = transfer(transferId, false);
		requireAddressedToMe(ctx, t);
		Integer documentId = documents.store(ctx, StockDocumentService.RECEIPT_UPLOAD, transferId, file,
				RECEIPT_UPLOAD_MAX, Set.of("xlsx", "pdf"));
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("documentID", documentId);
		if (!"xlsx".equals(StockDocumentService.extension(file.getOriginalFilename()))) {
			return m;
		}
		Map<Integer, Object[]> pending = new HashMap<>();
		for (Object[] l : lines(transferId)) {
			if (toIntOrZero(l[7]) == 0) {
				pending.put(toInt(l[0]), l);
			}
		}
		List<Map<String, Object>> lines = new ArrayList<>();
		List<Map<String, Object>> errors = new ArrayList<>();
		DataFormatter fmt = new DataFormatter();
		try (Workbook wb = new XSSFWorkbook(file.getInputStream())) {
			Sheet sheet = wb.getSheetAt(0);
			for (int r = 1; r <= sheet.getLastRowNum(); r++) {
				Row row = sheet.getRow(r);
				if (row == null || fmt.formatCellValue(row.getCell(0)).isBlank()) {
					continue;
				}
				int rowNo = r + 1;
				try {
					Integer lineId = wholeNumber(row.getCell(0), "Transfer Item ID");
					Object[] l = pending.get(lineId);
					if (l == null) {
						throw StockException.invalid("Transfer Item ID " + lineId + " is not a pending line of this transfer");
					}
					String batch = fmt.formatCellValue(row.getCell(2)).trim();
					if (!batch.isEmpty() && l[3] != null && !batch.equalsIgnoreCase(l[3].toString())) {
						throw StockException.invalid("Batch " + batch + " does not match the transfer's batch " + l[3]);
					}
					Integer actual = wholeNumber(row.getCell(5), "Actual Qty");
					Integer damaged = row.getCell(6) == null || fmt.formatCellValue(row.getCell(6)).isBlank() ? 0
							: wholeNumber(row.getCell(6), "Damaged Qty");
					if (actual < 0 || damaged < 0 || actual + damaged > toIntOrZero(l[5])) {
						throw StockException.invalid("Actual + damaged must be between 0 and the transferred quantity "
								+ toIntOrZero(l[5]));
					}
					Map<String, Object> x = new LinkedHashMap<>();
					x.put("transferItemID", lineId);
					x.put("itemName", l[2]);
					x.put("batchNo", l[3]);
					x.put("transferredQty", toIntOrZero(l[5]));
					x.put("actualQty", actual);
					x.put("damagedQty", damaged);
					String reason = fmt.formatCellValue(row.getCell(7)).trim();
					x.put("reason", reason.isEmpty() ? null : reason);
					String remarks = fmt.formatCellValue(row.getCell(8)).trim();
					x.put("damageRemarks", remarks.isEmpty() ? null : remarks);
					lines.add(x);
				} catch (StockException e) {
					Map<String, Object> err = new LinkedHashMap<>();
					err.put("rowNo", rowNo);
					err.put("message", e.getMessage());
					errors.add(err);
				}
			}
		} catch (IOException | RuntimeException e) {
			if (e instanceof StockException) {
				throw (StockException) e;
			}
			throw StockException.invalid("The Excel file could not be read: " + e.getMessage());
		}
		m.put("lines", lines);
		m.put("errors", errors);
		return m;
	}

	/* ------------------------------------------------------------------ */

	private void requireReceiver(StockContext ctx) {
		// National receives only returns of damaged items (STOP-689 discrepancy Return)
		support.requireLevel(ctx, "receive stock", StockContext.NATIONAL, StockContext.STATE, StockContext.DISTRICT,
				StockContext.BLOCK);
		if (!ctx.approver && !ctx.requester) {
			throw StockException.forbidden("Only a National / State / District Store Manager or a Block / TU Store User "
					+ "can receive stock");
		}
	}

	private void requireAddressedToMe(StockContext ctx, Object[] t) {
		if (!ctx.storeId.equals(toInt(t[5]))) {
			throw StockException.forbidden("Transfer " + t[1] + " is not addressed to your store");
		}
	}

	/** [MovementID, MovementNumber, MovementDate, ReferenceNumber, From, To, Status]; lock = SELECT ... FOR UPDATE. */
	private Object[] transfer(Integer id, boolean lock) {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = em.createNativeQuery("SELECT m.MovementID, m.MovementNumber, m.MovementDate, "
				+ "m.ReferenceNumber, m.FromFacilityID, m.ToFacilityID, m.Status FROM t_inventory_movement m "
				+ "WHERE m.MovementID = :id AND m.MovementType = 'TRANSFER' AND m.Deleted = 0" + (lock ? " FOR UPDATE" : ""))
				.setParameter("id", id).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Transfer " + id + " was not found");
		}
		return rows.get(0);
	}

	/** [LineID, ItemID, ItemName, BatchNo, ExpiryDate, TransferredQty, UnitCost, receiptLinesCount]. */
	@SuppressWarnings("unchecked")
	private List<Object[]> lines(Integer transferId) {
		return em.createNativeQuery("SELECT l.MovementLineID, l.ItemID, i.ItemName, l.BatchNo, l.ExpiryDate, "
				+ "l.TransferredQuantity, l.UnitCost, (SELECT COUNT(*) FROM t_inventory_movement_line rl "
				+ "JOIN t_inventory_movement r ON r.MovementID = rl.MovementID AND r.MovementType = 'RECEIPT' "
				+ "AND r.Deleted = 0 WHERE rl.AgainstMovementLineID = l.MovementLineID AND rl.Deleted = 0) "
				+ "FROM t_inventory_movement_line l LEFT JOIN m_item i ON i.ItemID = l.ItemID "
				+ "WHERE l.MovementID = :id AND l.Deleted = 0 ORDER BY l.MovementLineID").setParameter("id", transferId)
				.getResultList();
	}

	private static Integer wholeNumber(Cell cell, String column) {
		if (cell == null) {
			throw StockException.invalid(column + " is empty");
		}
		try {
			if (cell.getCellType() == CellType.NUMERIC) {
				double d = cell.getNumericCellValue();
				if (d != Math.floor(d)) {
					throw StockException.invalid(column + " must be a whole number");
				}
				return (int) d;
			}
			return Integer.valueOf(new DataFormatter().formatCellValue(cell).trim());
		} catch (NumberFormatException | IllegalStateException e) {
			throw StockException.invalid(column + " must be a whole number");
		}
	}
}
