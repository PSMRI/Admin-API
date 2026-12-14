package com.iemr.admin.service.inventorymovement;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.inventorymovement.InventoryAudit;
import com.iemr.admin.data.inventorymovement.InventoryMovement;
import com.iemr.admin.data.inventorymovement.InventoryMovementLine;
import com.iemr.admin.model.inventorymovement.InventoryMovementRequest;
import com.iemr.admin.repo.inventorymovement.InventoryAuditRepo;
import com.iemr.admin.repo.inventorymovement.InventoryMovementLineRepo;
import com.iemr.admin.repo.inventorymovement.InventoryMovementRepo;
import com.iemr.admin.repo.stockEntry.ItemStockEntryRepo;
import com.iemr.admin.model.indent.IndentTransferCheck;
import com.iemr.admin.service.indent.IndentService;

@Service
public class InventoryMovementServiceImpl implements InventoryMovementService {

	@Autowired
	private InventoryMovementRepo movementRepo;
	@Autowired
	private InventoryMovementLineRepo lineRepo;
	@Autowired
	private InventoryAuditRepo auditRepo;
	@Autowired
	private ItemStockEntryRepo itemStockEntryRepo;
	@Autowired
	private IndentService indentService;
	@Autowired
	private com.iemr.admin.service.stockmovement.StockSupport stockSupport;

	@Override
	@Transactional
	public InventoryMovement save(InventoryMovementRequest request, Integer userId) {
		validate(request);
		String type = request.getMovementType().trim().toUpperCase();

		// TRANSFER against an indent: lock the indent row and check status, stores,
		// role and pendingQty inside THIS transaction, before anything is written.
		// A concurrent transfer against the same indent waits on the lock.
		boolean againstIndent = "TRANSFER".equals(type) && request.getAgainstIndentId() != null;
		if (againstIndent) {
			indentService.lockAndValidateTransfer(userId, toIndentCheck(request));
		}

		// RECEIPT of a transfer: lock the transfer row so it cannot be cancelled at the same time
		InventoryMovement receivedTransfer = null;
		if ("RECEIPT".equals(type) && request.getAgainstMovementId() != null) {
			receivedTransfer = lockReceivableTransfer(request);
		}

		InventoryMovement movement = new InventoryMovement();
		movement.setMovementNumber(generateNumber(type));
		movement.setMovementType(type);
		movement.setMovementDate(request.getMovementDate() == null
				? Date.valueOf(LocalDate.now()) : request.getMovementDate());
		movement.setReferenceNumber(trim(request.getReferenceNumber()));
		movement.setFromFacilityId(request.getFromFacilityId());
		movement.setToFacilityId(request.getToFacilityId());
		movement.setAgainstIndentId(request.getAgainstIndentId());
		movement.setAgainstMovementId("RECEIPT".equals(type) ? request.getAgainstMovementId() : null);
		movement.setCampFacilityId(request.getCampFacilityId());
		movement.setStatus(initialStatus(type, request.getStatus()));
		movement.setRemarks(trim(request.getRemarks()));
		movement.setReason(trim(request.getReason()));
		movement.setCreatedBy(String.valueOf(userId));
		movement.setDeleted(false);
		movement = movementRepo.save(movement);

		List<InventoryMovementLine> lines = new ArrayList<>();
		for (InventoryMovementRequest.InventoryMovementLineRequest lineRequest : request.getLines()) {
			InventoryMovementLine line = new InventoryMovementLine();
			line.setMovementId(movement.getMovementId());
			line.setIndentItemId(againstIndent ? lineRequest.getIndentItemId() : null);
			line.setItemId(lineRequest.getItemId());
			line.setAssetId(lineRequest.getAssetId());
			line.setBatchNo(trim(lineRequest.getBatchNo()));
			line.setExpiryDate(lineRequest.getExpiryDate());
			line.setRequestedQuantity(lineRequest.getRequestedQuantity());
			line.setApprovedQuantity(lineRequest.getApprovedQuantity());
			line.setTransferredQuantity(lineRequest.getTransferredQuantity());
			line.setActualQuantity(lineRequest.getActualQuantity());
			line.setDamagedQuantity(lineRequest.getDamagedQuantity());
			line.setReturnedQuantity(lineRequest.getReturnedQuantity());
			line.setIssuedQuantity(lineRequest.getIssuedQuantity());
			line.setRemarks(trim(lineRequest.getRemarks()));
			line.setDeleted(false);
			lines.add(line);
		}
		lineRepo.saveAll(lines);

		applyStockMovement(type, movement, lines);
		audit("INVENTORY_MOVEMENT", movement.getMovementId(), "SAVE",
				null, movement.getStatus(), userId);
		if (receivedTransfer != null) {
			String old = receivedTransfer.getStatus();
			receivedTransfer.setStatus("Received");
			movementRepo.save(receivedTransfer);
			audit("INVENTORY_MOVEMENT", receivedTransfer.getMovementId(), "RECEIVED", old, "Received", userId);
		}
		if (againstIndent) {
			// same transaction: the indent moves to Fulfilled together with the transfer
			movement.setIndentId(request.getAgainstIndentId());
			movement.setIndentStatus(indentService.refreshFulfilmentInTransaction(
					request.getAgainstIndentId(), String.valueOf(userId)));
		}
		return movement;
	}

	@Override
	@Transactional
	public InventoryMovement cancelTransfer(Integer movementId, String reason, Integer userId,
			Integer senderFacilityId) {
		if (movementId == null) {
			throw new IllegalArgumentException("movementId is required");
		}
		if (trim(reason).isEmpty()) {
			throw new IllegalArgumentException("Cancel reason is mandatory");
		}
		InventoryMovement peek = movementRepo.findById(movementId)
				.filter(m -> !Boolean.TRUE.equals(m.getDeleted()))
				.orElseThrow(() -> new IllegalArgumentException("Transfer " + movementId + " not found"));
		// lock order: indent first (same as transfer save), then the transfer row (same as receipt save)
		if (peek.getAgainstIndentId() != null) {
			indentService.refreshFulfilmentInTransaction(peek.getAgainstIndentId(), String.valueOf(userId));
		}
		InventoryMovement movement = movementRepo.lockById(movementId);
		if (movement == null) {
			throw new IllegalArgumentException("Transfer " + movementId + " not found");
		}
		if (!"TRANSFER".equalsIgnoreCase(movement.getMovementType())) {
			throw new IllegalArgumentException("Only a TRANSFER can be cancelled");
		}
		if (senderFacilityId == null || !senderFacilityId.equals(movement.getFromFacilityId())) {
			throw new IllegalArgumentException("Only the sending store can cancel this transfer");
		}
		if (isStatus(movement.getStatus(), "CANCELLED")) {
			throw new IllegalArgumentException("Transfer is already cancelled");
		}
		if (isStatus(movement.getStatus(), "RECEIVED")
				|| movementRepo.existsByMovementTypeAndAgainstMovementIdAndDeletedFalse("RECEIPT",
						movement.getMovementId())
				|| (!trim(movement.getReferenceNumber()).isEmpty()
						&& movementRepo.existsByMovementTypeAndReferenceNumberAndFromFacilityIdAndToFacilityIdAndDeletedFalse(
								"RECEIPT", movement.getReferenceNumber(), movement.getFromFacilityId(),
								movement.getToFacilityId()))) {
			throw new IllegalArgumentException("Transfer has already been received and cannot be cancelled");
		}

		boolean stockWasDeducted = isStatus(movement.getStatus(), "IN_TRANSIT");
		List<InventoryMovementLine> lines = lineRepo
				.findByMovementIdAndDeletedFalseOrderByMovementLineIdAsc(movement.getMovementId());
		if (stockWasDeducted) {
			for (InventoryMovementLine line : lines) {
				restoreBatchStock(movement.getFromFacilityId(), line);
				if (line.getItemId() != null && qty(line.getTransferredQuantity()) > 0) {
					stockSupport.ledger(movement.getFromFacilityId(), line.getItemId(), line.getBatchNo(),
							line.getExpiryDate(), "TRANSFER_CANCEL", qty(line.getTransferredQuantity()), 0,
							line.getUnitCost(), "TRANSFER", movement.getMovementId(), movement.getMovementNumber(),
							stockSupport.userName(userId));
				}
			}
		}
		String oldStatus = movement.getStatus();
		movement.setStatus("Cancelled");
		movement.setReason(trim(movement.getReason()).isEmpty() ? trim(reason)
				: movement.getReason() + " | Cancelled: " + trim(reason));
		movement = movementRepo.save(movement);
		audit("INVENTORY_MOVEMENT", movement.getMovementId(), "CANCEL", oldStatus, "Cancelled", userId);

		if (movement.getAgainstIndentId() != null) {
			movement.setIndentId(movement.getAgainstIndentId());
			movement.setIndentStatus(indentService.refreshFulfilmentInTransaction(
					movement.getAgainstIndentId(), String.valueOf(userId)));
		}
		return movement;
	}

	/**
	 * Locks and checks the TRANSFER a RECEIPT is against: it must exist, not be
	 * cancelled or already received, and the stores must match. Missing receipt
	 * stores are taken from the transfer.
	 */
	private InventoryMovement lockReceivableTransfer(InventoryMovementRequest request) {
		InventoryMovement transfer = movementRepo.lockById(request.getAgainstMovementId());
		if (transfer == null || !"TRANSFER".equalsIgnoreCase(transfer.getMovementType())) {
			throw new IllegalArgumentException("Transfer " + request.getAgainstMovementId() + " not found");
		}
		if (isStatus(transfer.getStatus(), "CANCELLED")) {
			throw new IllegalArgumentException("Transfer " + transfer.getMovementNumber() + " was cancelled");
		}
		if (isStatus(transfer.getStatus(), "RECEIVED") || movementRepo
				.existsByMovementTypeAndAgainstMovementIdAndDeletedFalse("RECEIPT", transfer.getMovementId())) {
			throw new IllegalArgumentException("Transfer " + transfer.getMovementNumber() + " is already received");
		}
		if (request.getFromFacilityId() == null) {
			request.setFromFacilityId(transfer.getFromFacilityId());
		}
		if (request.getToFacilityId() == null) {
			request.setToFacilityId(transfer.getToFacilityId());
		}
		if (!request.getFromFacilityId().equals(transfer.getFromFacilityId())
				|| !request.getToFacilityId().equals(transfer.getToFacilityId())) {
			throw new IllegalArgumentException("Receipt stores must match transfer " + transfer.getMovementNumber());
		}
		return transfer;
	}

	/** Puts a cancelled transfer line's quantity back into the sender's batch (or a new entry). */
	private void restoreBatchStock(Integer facilityId, InventoryMovementLine line) {
		Integer quantity = line.getTransferredQuantity();
		if (line.getItemId() == null || quantity == null || quantity <= 0) {
			return;
		}
		List<com.iemr.admin.data.stockentry.ItemStockEntry> batches =
				itemStockEntryRepo.findByFacilityIDAndItemIDAndDeleted(facilityId, line.getItemId(), false);
		com.iemr.admin.data.stockentry.ItemStockEntry batch = batches.stream()
				.filter(b -> line.getBatchNo() == null || line.getBatchNo().equalsIgnoreCase(b.getBatchNo()))
				.findFirst().orElse(null);
		if (batch != null) {
			batch.setQuantityInHand((batch.getQuantityInHand() == null ? 0 : batch.getQuantityInHand()) + quantity);
			itemStockEntryRepo.save(batch);
			return;
		}
		com.iemr.admin.data.stockentry.ItemStockEntry stock = new com.iemr.admin.data.stockentry.ItemStockEntry();
		stock.setFacilityID(facilityId);
		stock.setItemID(line.getItemId());
		stock.setQuantity(quantity);
		stock.setQuantityInHand(quantity);
		stock.setBatchNo(trim(line.getBatchNo()));
		stock.setExpiryDate(line.getExpiryDate());
		stock.setEntryType("transferCancel");
		stock.setEntryTypeID(line.getMovementId());
		stock.setDeleted(false);
		stock.setProcessed('N');
		itemStockEntryRepo.save(stock);
	}

	private IndentTransferCheck toIndentCheck(InventoryMovementRequest request) {
		IndentTransferCheck check = new IndentTransferCheck();
		check.setAgainstIndentId(request.getAgainstIndentId());
		check.setUsrMappingId(request.getUsrMappingId());
		check.setFromFacilityId(request.getFromFacilityId());
		check.setToFacilityId(request.getToFacilityId());
		int index = 0;
		for (InventoryMovementRequest.InventoryMovementLineRequest l : request.getLines()) {
			IndentTransferCheck.Line line = new IndentTransferCheck.Line();
			line.setLineIndex(index++);
			line.setIndentItemId(l.getIndentItemId());
			line.setItemId(l.getItemId());
			line.setAssetId(l.getAssetId());
			line.setTransferredQuantity(l.getTransferredQuantity());
			check.getLines().add(line);
		}
		return check;
	}

	/** "In Transit", "IN_TRANSIT" and "in-transit" are the same status. */
	private static boolean isStatus(String status, String expected) {
		return status != null
				&& status.trim().toUpperCase().replace(' ', '_').replace('-', '_').equals(expected);
	}

	@Override
	public List<InventoryMovement> getByType(String movementType) {
		return movementRepo.findByMovementTypeAndDeletedFalseOrderByMovementDateDescMovementIdDesc(
				movementType.trim().toUpperCase());
	}

	private static int qty(Integer q) {
		return q == null ? 0 : q;
	}

	/** S9.4: every stock change of a movement is written to t_stock_ledger as well. */
	private void postLedger(Integer facilityId, InventoryMovementLine line, String movementType, int inQty, int outQty,
			InventoryMovement movement) {
		if (facilityId == null || line.getItemId() == null || (inQty <= 0 && outQty <= 0)) {
			return;
		}
		String user = movement.getCreatedBy();
		try {
			user = stockSupport.userName(Integer.valueOf(movement.getCreatedBy()));
		} catch (RuntimeException e) {
			// keep the stored value
		}
		stockSupport.ledger(facilityId, line.getItemId(), line.getBatchNo(), line.getExpiryDate(), movementType, inQty,
				outQty, line.getUnitCost(), movement.getMovementType(), movement.getMovementId(),
				movement.getMovementNumber(), user);
	}

	private void applyStockMovement(String type, InventoryMovement movement,
			List<InventoryMovementLine> lines) {
		if ("CAMP_ISSUE".equals(type) && isStatus(movement.getStatus(), "ISSUED")) {
			for (InventoryMovementLine line : lines) {
				reduceBatchStock(movement.getFromFacilityId(), line.getItemId(),
						line.getBatchNo(), line.getIssuedQuantity());
				postLedger(movement.getFromFacilityId(), line, "CAMP_ISSUE", 0, qty(line.getIssuedQuantity()), movement);
			}
		}
		// status is saved as "In Transit" / "Received" (initialStatus), so compare normalised
		if ("TRANSFER".equals(type) && isStatus(movement.getStatus(), "IN_TRANSIT")) {
			for (InventoryMovementLine line : lines) {
				reduceBatchStock(movement.getFromFacilityId(), line.getItemId(),
						line.getBatchNo(), line.getTransferredQuantity());
				postLedger(movement.getFromFacilityId(), line, "TRANSFER_OUT", 0, qty(line.getTransferredQuantity()),
						movement);
			}
		}
		if ("RECEIPT".equals(type) && isStatus(movement.getStatus(), "RECEIVED")) {
			for (InventoryMovementLine line : lines) {
				int actual = line.getActualQuantity() == null ? 0 : line.getActualQuantity();
				if (actual > 0) {
					addStock(movement.getToFacilityId(), line);
					postLedger(movement.getToFacilityId(), line, "RECEIPT_IN", actual, 0, movement);
				}
			}
		}
		if ("LOCAL_PURCHASE".equals(type) && "Approved".equalsIgnoreCase(movement.getStatus())) {
			for (InventoryMovementLine line : lines) {
				Integer quantity = line.getApprovedQuantity();
				if (quantity == null || quantity <= 0) {
					throw new IllegalArgumentException(
							"Approved quantity is required for approved local purchase");
				}
				line.setActualQuantity(quantity);
				addStock(movement.getToFacilityId(), line);
				postLedger(movement.getToFacilityId(), line, "LOCAL_PURCHASE", quantity, 0, movement);
			}
		}
	}

	private void reduceBatchStock(Integer facilityId, Integer itemId, String batchNo, Integer quantity) {
		if (facilityId == null || itemId == null || quantity == null || quantity <= 0) {
			throw new IllegalArgumentException("Facility, item and quantity are required for stock movement");
		}
		List<com.iemr.admin.data.stockentry.ItemStockEntry> batches =
				itemStockEntryRepo.findByFacilityIDAndItemIDAndQuantityInHandGreaterThanAndDeleted(
						facilityId, itemId, 0, false);
		com.iemr.admin.data.stockentry.ItemStockEntry selected = batches.stream()
				.filter(batch -> batchNo == null
						|| batchNo.equalsIgnoreCase(batch.getBatchNo()))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException(
						"No available stock batch was found for item " + itemId));
		if (selected.getQuantityInHand() < quantity) {
			throw new IllegalArgumentException("Insufficient stock for item " + itemId);
		}
		selected.setQuantityInHand(selected.getQuantityInHand() - quantity);
		itemStockEntryRepo.save(selected);
	}

	private void addStock(Integer facilityId,
			InventoryMovementLine line) {
		com.iemr.admin.data.stockentry.ItemStockEntry stock =
				new com.iemr.admin.data.stockentry.ItemStockEntry();
		stock.setFacilityID(facilityId);
		stock.setItemID(line.getItemId());
		stock.setQuantity(line.getActualQuantity());
		stock.setQuantityInHand(line.getActualQuantity());
		stock.setBatchNo(trim(line.getBatchNo()));
		stock.setExpiryDate(line.getExpiryDate());
		stock.setEntryType("physicalReceipt");
		stock.setEntryTypeID(line.getMovementId());
		stock.setDeleted(false);
		stock.setProcessed('N');
		itemStockEntryRepo.save(stock);
	}

	private void validate(InventoryMovementRequest request) {
		if (request == null || trim(request.getMovementType()).isEmpty()) {
			throw new IllegalArgumentException("Movement type is required");
		}
		String type = request.getMovementType().trim().toUpperCase();
		if (!List.of("INDENT", "TRANSFER", "RECEIPT", "LOCAL_PURCHASE", "CAMP_ISSUE")
				.contains(type)) {
			throw new IllegalArgumentException("Unsupported movement type");
		}
		if (request.getLines() == null || request.getLines().isEmpty()) {
			throw new IllegalArgumentException("At least one movement line is required");
		}
		for (InventoryMovementRequest.InventoryMovementLineRequest line : request.getLines()) {
			Integer quantity = "INDENT".equals(type) ? line.getRequestedQuantity()
					: "RECEIPT".equals(type) ? line.getActualQuantity()
					: "CAMP_ISSUE".equals(type) ? line.getIssuedQuantity()
					: line.getTransferredQuantity();
			if (line.getItemId() == null
					&& ("INDENT".equals(type) || "TRANSFER".equals(type)
							|| "RECEIPT".equals(type) || "CAMP_ISSUE".equals(type))) {
				throw new IllegalArgumentException("Item ID is required");
			}
			if (quantity != null && quantity < 0) {
				throw new IllegalArgumentException("Movement quantities cannot be negative");
			}
		}
	}

	private String initialStatus(String type, String status) {
		if ("INDENT".equals(type)) {
			return trim(status).isEmpty() ? "Submitted" : status;
		}
		if ("TRANSFER".equals(type)) {
			return trim(status).isEmpty() ? "In Transit" : status;
		}
		if ("RECEIPT".equals(type)) {
			return "Received";
		}
		if ("LOCAL_PURCHASE".equals(type)) {
			return trim(status).isEmpty() ? "Pending" : status;
		}
		return "Issued";
	}

	private String generateNumber(String type) {
		String prefix = switch (type) {
			case "INDENT" -> "IND";
			case "TRANSFER" -> "TRF";
			case "RECEIPT" -> "RCT";
			case "LOCAL_PURCHASE" -> "LP";
			default -> "CAMP";
		};
		return prefix + "/" + LocalDate.now().getYear() + "/" + System.currentTimeMillis();
	}

	private void audit(String entityType, Integer entityId, String action,
			String oldValue, String newValue, Integer userId) {
		InventoryAudit audit = new InventoryAudit();
		audit.setEntityType(entityType);
		audit.setEntityId(entityId);
		audit.setAction(action);
		audit.setOldValue(oldValue);
		audit.setNewValue(newValue);
		audit.setCreatedBy(String.valueOf(userId));
		auditRepo.save(audit);
	}

	private String trim(String value) {
		return value == null ? "" : value.trim();
	}
}
