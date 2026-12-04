package com.iemr.admin.repo.inventorymovement;

import java.util.List;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.inventorymovement.InventoryMovementLine;

@Repository
public interface InventoryMovementLineRepo extends CrudRepository<InventoryMovementLine, Integer> {
	List<InventoryMovementLine> findByMovementIdAndDeletedFalseOrderByMovementLineIdAsc(Integer movementId);
}
