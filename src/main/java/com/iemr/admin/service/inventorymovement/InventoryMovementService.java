package com.iemr.admin.service.inventorymovement;

import java.util.List;

import com.iemr.admin.data.inventorymovement.InventoryMovement;
import com.iemr.admin.model.inventorymovement.InventoryMovementRequest;

public interface InventoryMovementService {
	InventoryMovement save(InventoryMovementRequest request, Integer userId);
	List<InventoryMovement> getByType(String movementType);

	/**
	 * Cancel a TRANSFER that has not been received: puts the stock back in the
	 * sending store and, when it was against an indent, recalculates the indent's
	 * fulfilment in the same transaction.
	 */
	InventoryMovement cancelTransfer(Integer movementId, String reason, Integer userId, Integer senderFacilityId);
}
