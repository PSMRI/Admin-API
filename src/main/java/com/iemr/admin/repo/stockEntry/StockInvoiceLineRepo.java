package com.iemr.admin.repo.stockEntry;

import java.util.List;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.stockentry.StockInvoiceLine;

@Repository
public interface StockInvoiceLineRepo extends CrudRepository<StockInvoiceLine, Integer> {
	List<StockInvoiceLine> findByStockInvoiceIdAndDeletedFalseOrderByStockInvoiceLineIdAsc(Integer stockInvoiceId);
}
