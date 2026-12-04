package com.iemr.admin.repo.inventorymovement;

import java.util.List;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.inventorymovement.InventoryMovement;

import jakarta.persistence.LockModeType;

@Repository
public interface InventoryMovementRepo extends CrudRepository<InventoryMovement, Integer> {
	List<InventoryMovement> findByMovementTypeAndDeletedFalseOrderByMovementDateDescMovementIdDesc(
			String movementType);
	List<InventoryMovement> findByFromFacilityIdAndDeletedFalseOrderByMovementDateDescMovementIdDesc(
			Integer fromFacilityId);
	List<InventoryMovement> findByToFacilityIdAndDeletedFalseOrderByMovementDateDescMovementIdDesc(
			Integer toFacilityId);

	/** SELECT … FOR UPDATE on a movement: serialises receipt and cancel of the same transfer. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT m FROM InventoryMovement m WHERE m.movementId = :id AND m.deleted = false")
	InventoryMovement lockById(@Param("id") Integer movementId);

	/** A RECEIPT saved against this transfer (AgainstMovementID). */
	boolean existsByMovementTypeAndAgainstMovementIdAndDeletedFalse(String movementType, Integer againstMovementId);

	/** Legacy: a RECEIPT recorded for a transfer with the same reference number and stores. */
	boolean existsByMovementTypeAndReferenceNumberAndFromFacilityIdAndToFacilityIdAndDeletedFalse(
			String movementType, String referenceNumber, Integer fromFacilityId, Integer toFacilityId);
}
