package com.iemr.admin.repo.stockEntry;

import java.util.List;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.stockentry.StockInvoice;

@Repository
public interface StockInvoiceRepo extends CrudRepository<StockInvoice, Integer> {
	boolean existsBySupplierIdAndInvoiceNumberAndDeletedFalse(Integer supplierId, String invoiceNumber);
	List<StockInvoice> findByFacilityIdAndDeletedFalseOrderByEntryDateDescStockInvoiceIdDesc(Integer facilityId);
}
