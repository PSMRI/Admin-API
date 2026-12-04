package com.iemr.admin.repo.inventorymovement;

import java.util.List;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.inventorymovement.InventoryAudit;

@Repository
public interface InventoryAuditRepo extends CrudRepository<InventoryAudit, Integer> {
	List<InventoryAudit> findAllByOrderByAuditIdDesc();
}
