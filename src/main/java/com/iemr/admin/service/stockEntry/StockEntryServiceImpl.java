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
package com.iemr.admin.service.stockEntry;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.iemr.admin.data.items.ItemMaster;
import com.iemr.admin.data.stockExit.ItemStockExit;
import com.iemr.admin.data.stockentry.ItemStockEntry;
import com.iemr.admin.data.stockentry.PhysicalStockEntry;
import com.iemr.admin.repo.stockEntry.ItemStockEntryRepo;
import com.iemr.admin.repo.stockEntry.PhysicalStockEntryRepo;
import com.iemr.admin.repo.stockEntry.StockInvoiceRepo;
import com.iemr.admin.repo.stockEntry.StockInvoiceLineRepo;
import com.iemr.admin.data.stockentry.StockInvoice;
import com.iemr.admin.data.stockentry.StockInvoiceLine;
import com.iemr.admin.model.stockentry.StockInvoiceRequest;
import com.iemr.admin.repository.item.ItemRepo;
import com.iemr.admin.repository.store.MainStoreRepo;
import com.iemr.admin.service.item.ItemService;
import com.iemr.admin.repo.manufacturer.ManufacturerRepo;
import com.iemr.admin.repo.supplier.SupplierRepo;
import java.util.HashSet;
import java.util.Set;

import jakarta.transaction.Transactional;


@Service
public class StockEntryServiceImpl implements StockEntryService {

	@Autowired
	PhysicalStockEntryRepo physicalStockEntryRepo;

	@Autowired
	ItemStockEntryRepo itemStockEntryRepo;
	
	@Autowired
	ItemService itemService;

	@Autowired
	StockInvoiceRepo stockInvoiceRepo;

	@Autowired
	StockInvoiceLineRepo stockInvoiceLineRepo;

	@Autowired
	ItemRepo itemRepo;

	@Autowired
	MainStoreRepo mainStoreRepo;

	@Autowired
	ManufacturerRepo manufacturerRepo;

	@Autowired
	SupplierRepo supplierRepo;

	@Autowired
	@org.springframework.context.annotation.Lazy
	com.iemr.admin.service.stockmovement.StockReportService stockReportService;

	private static final Logger logger = LoggerFactory.getLogger(StockEntryServiceImpl.class);

	@Override
	@Transactional
	public StockInvoice saveStockInvoice(StockInvoiceRequest request, Integer userId, Integer facilityId,
			Integer providerServiceMapId) {
		validateStockInvoice(request);

		if (stockInvoiceRepo.existsBySupplierIdAndInvoiceNumberAndDeletedFalse(
				request.getSupplierId(), request.getInvoiceNumber().trim())) {
			throw new IllegalArgumentException("Invoice number already exists for this supplier");
		}
		if (mainStoreRepo.findByFacilityIDAndDeleted(facilityId, false) == null) {
			throw new IllegalArgumentException("National stock store is not active");
		}
		if (manufacturerRepo.findById(request.getManufacturerId()).isEmpty()) {
			throw new IllegalArgumentException("Manufacturer was not found");
		}
		if (supplierRepo.findById(request.getSupplierId()).isEmpty()) {
			throw new IllegalArgumentException("Supplier was not found");
		}

		Date entryDate = request.getEntryDate();
		if (entryDate == null) {
			entryDate = Date.valueOf(LocalDate.now());
		}

		StockInvoice invoice = new StockInvoice();
		invoice.setEntryDate(entryDate);
		invoice.setInvoiceDate(request.getInvoiceDate());
		invoice.setManufacturerId(request.getManufacturerId());
		invoice.setSupplierId(request.getSupplierId());
		invoice.setInvoiceCost(request.getInvoiceCost().setScale(2, RoundingMode.HALF_UP));
		invoice.setItemClass(request.getItemClass().trim());
		invoice.setReferenceNumber(request.getReferenceNumber().trim());
		invoice.setInvoiceNumber(request.getInvoiceNumber().trim());
		invoice.setPurchaseOrderNumber(trimToNull(request.getPurchaseOrderNumber()));
		invoice.setFacilityId(facilityId);
		invoice.setProviderServiceMapId(providerServiceMapId);
		invoice.setStatus("Saved");
		invoice.setDeleted(false);
		invoice.setCreatedBy(String.valueOf(userId));
		invoice = stockInvoiceRepo.save(invoice);

		List<StockInvoiceLine> invoiceLines = new ArrayList<>();
		List<ItemStockEntry> stockLines = new ArrayList<>();
		for (StockInvoiceRequest.StockInvoiceLineRequest lineRequest : request.getLines()) {
			ItemMaster item = itemRepo.findById(lineRequest.getItemId())
					.filter(itemMaster -> !Boolean.TRUE.equals(itemMaster.getDeleted()))
					.orElseThrow(() -> new IllegalArgumentException("Active item was not found"));

			boolean isMedical = Boolean.TRUE.equals(item.getIsMedical());
			boolean requestedMedicine = "Medicines".equalsIgnoreCase(request.getItemClass());
			if (isMedical != requestedMedicine) {
				throw new IllegalArgumentException("Item class does not match item: " + item.getItemName());
			}
			if (requestedMedicine
					&& (isBlank(lineRequest.getBatchNo())
							|| lineRequest.getExpiryDate() == null
							|| lineRequest.getExpiryDate().toLocalDate().isBefore(LocalDate.now().plusDays(1)))) {
				throw new IllegalArgumentException("Batch number and a future expiry date are required for medicines");
			}

			// E3: line amount from the unrounded per-item cost (100 / 3 = 33.3333 x 3 = 100.00), or the
			// line amount sent; per-item cost stored to 2 decimals
			BigDecimal perItemCost = lineRequest.getPerItemCost().setScale(2, RoundingMode.HALF_UP);
			BigDecimal lineAmount = (lineRequest.getLineAmount() != null ? lineRequest.getLineAmount()
					: lineRequest.getPerItemCost().multiply(BigDecimal.valueOf(lineRequest.getQuantity())))
					.setScale(2, RoundingMode.HALF_UP);

			StockInvoiceLine invoiceLine = new StockInvoiceLine();
			invoiceLine.setStockInvoiceId(invoice.getStockInvoiceId());
			invoiceLine.setItemId(item.getItemID());
			invoiceLine.setQuantity(lineRequest.getQuantity());
			invoiceLine.setPerItemCost(perItemCost);
			invoiceLine.setLineAmount(lineAmount);
			invoiceLine.setBatchNo(trimToNull(lineRequest.getBatchNo()));
			invoiceLine.setExpiryDate(lineRequest.getExpiryDate());
			invoiceLine.setDeleted(false);
			invoiceLines.add(invoiceLine);

			ItemStockEntry stockLine = new ItemStockEntry();
			stockLine.setFacilityID(facilityId);
			stockLine.setItemID(item.getItemID());
			stockLine.setQuantity(lineRequest.getQuantity());
			stockLine.setQuantityInHand(lineRequest.getQuantity());
			stockLine.setTotalCostPrice(lineAmount.doubleValue());
			stockLine.setBatchNo(trimToNull(lineRequest.getBatchNo()));
			stockLine.setExpiryDate(lineRequest.getExpiryDate());
			stockLine.setEntryType("stockInvoice");
			stockLine.setEntryTypeID(invoice.getStockInvoiceId());
			stockLine.setDeleted(false);
			stockLine.setProcessed('N');
			stockLine.setCreatedBy(String.valueOf(userId));
			stockLines.add(stockLine);
		}

		stockInvoiceLineRepo.saveAll(invoiceLines);
		itemStockEntryRepo.saveAll(stockLines);
		return invoice;
	}

	@Override
	public List<StockInvoice> getStockInvoices(Integer facilityId) {
		return stockInvoiceRepo.findByFacilityIdAndDeletedFalseOrderByEntryDateDescStockInvoiceIdDesc(facilityId);
	}

	private void validateStockInvoice(StockInvoiceRequest request) {
		if (request == null) {
			throw new IllegalArgumentException("Stock invoice request is required");
		}
		if (request.getManufacturerId() == null || request.getSupplierId() == null) {
			throw new IllegalArgumentException("Manufacturer and supplier are required");
		}
		if (request.getInvoiceDate() == null) {
			throw new IllegalArgumentException("Invoice date is required");
		}
		if (request.getInvoiceDate().toLocalDate().isAfter(LocalDate.now())) {
			throw new IllegalArgumentException("Invoice date cannot be in the future");
		}
		if (request.getEntryDate() != null
				&& request.getEntryDate().toLocalDate().isAfter(LocalDate.now())) {
			throw new IllegalArgumentException("Entry date cannot be in the future");
		}
		if (request.getInvoiceCost() == null || request.getInvoiceCost().signum() < 0) {
			throw new IllegalArgumentException("Invoice cost must be zero or greater");
		}
		if (!"Consumables".equalsIgnoreCase(request.getItemClass())
				&& !"Medicines".equalsIgnoreCase(request.getItemClass())) {
			throw new IllegalArgumentException("Item class must be Consumables or Medicines");
		}
		if (isBlank(request.getReferenceNumber()) || isBlank(request.getInvoiceNumber())) {
			throw new IllegalArgumentException("Reference number and invoice number are required");
		}
		if (request.getLines() == null || request.getLines().isEmpty()) {
			throw new IllegalArgumentException("At least one item line is required");
		}

		Set<Integer> itemIds = new HashSet<>();
		for (StockInvoiceRequest.StockInvoiceLineRequest line : request.getLines()) {
			if (line == null || line.getItemId() == null || !itemIds.add(line.getItemId())) {
				throw new IllegalArgumentException("Item IDs must be present and unique in the invoice");
			}
			if (line.getQuantity() == null || line.getQuantity() <= 0) {
				throw new IllegalArgumentException("Line quantity must be greater than zero");
			}
			if (line.getPerItemCost() == null || line.getPerItemCost().signum() < 0) {
				throw new IllegalArgumentException("Per item cost must be zero or greater");
			}
		}
	}

	private boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	private String trimToNull(String value) {
		return isBlank(value) ? null : value.trim();
	}

	@Override
	@Transactional
	public PhysicalStockEntry savePhysicalStockEntry(PhysicalStockEntry physicalStockEntry) {
		// TODO Auto-generated method stub
		PhysicalStockEntry physicalStockEntryinput = physicalStockEntryRepo.save(physicalStockEntry);
		physicalStockEntry.getItemStockEntry().forEach(stock -> {
			stock.setEntryTypeID(physicalStockEntryinput.getPhyEntryID());
			stock.setEntryType("physicalStockEntry");
			stock.setQuantityInHand(stock.getQuantity());
		});
		try {
			physicalStockEntryinput.setItemStockEntry(
					(List<ItemStockEntry>) itemStockEntryRepo.saveAll(physicalStockEntry.getItemStockEntry()));
		} catch (DataIntegrityViolationException sqe) {
			physicalStockEntryinput.setDeleted(true);
			physicalStockEntryRepo.updateDelete(physicalStockEntryinput.getPhyEntryID(),true);
			throw sqe;
		} catch (Exception e) {
			logger.error("Error coccured");
		}
		// STOP-697 (S9.4): every stock movement is written to the stock ledger
		stockReportService.postPhysicalStockEntry(physicalStockEntryinput.getPhyEntryID(),
				physicalStockEntryinput.getRefNo(), physicalStockEntryinput.getCreatedBy());

		return physicalStockEntryinput;
	}

	@Override
	public List<ItemStockEntry> getItemBatchForStoreID(ItemStockEntry itemStockEntry) {
		// TODO Auto-generated method stub
		//Integer facilityID,Integer itemID,Integer quantityInHand,Boolean deleted);
		return itemStockEntryRepo.findByFacilityIDAndItemIDAndQuantityInHandGreaterThanAndDeleted(itemStockEntry.getFacilityID(),itemStockEntry.getItemID(),0,false);
	}

	public List<Object[]> getAllItemBatchForStoreID(Integer storeID,Integer[] itemStockID) {
		// TODO Auto-generated method stub
		//Integer facilityID,Integer itemID,Integer quantityInHand,Boolean deleted);
		return itemStockEntryRepo.getQuantityOfStock(itemStockID,storeID);
	}

	public Integer updateStocks(List<ItemStockExit> itemissueListUpdated){
		Integer cnt=0;
		for (ItemStockExit itemStockExit : itemissueListUpdated) {
			cnt=cnt+itemStockEntryRepo.updateStock(itemStockExit.getItemStockEntryID(), itemStockExit.getQuantityInHand()- itemStockExit.getQuantity());
		}
		
		
		return cnt;
		
	}
	@Override
	public List<ItemStockEntry> getItemStockForStoreIDOrderByEntryDateAsc(Integer facilityID, Integer itemID) {
		// TODO Auto-generated method stub
		return itemStockEntryRepo.findByFacilityIDAndItemIDAndDeletedAndQuantityInHandGreaterThanOrderByCreatedByAsc(facilityID,itemID,false,0);
	}

	@Override
	public List<ItemStockEntry> getItemStockForStoreIDOrderByEntryDateDesc(Integer facilityID, Integer itemID) {
		// TODO Auto-generated method stub
		return itemStockEntryRepo.findByFacilityIDAndItemIDAndDeletedAndQuantityInHandGreaterThanOrderByCreatedByDesc(facilityID,itemID,false,0);
	}

	@Override
	public List<ItemStockEntry> getItemStockForStoreIDOrderByExpiryDate(Integer facilityID, Integer itemID) {
		// TODO Auto-generated method stub
		return itemStockEntryRepo.findByFacilityIDAndItemIDAndDeletedAndQuantityInHandGreaterThanOrderByExpiryDateDesc(facilityID,itemID,false,0);
	};
	
public List<ItemStockEntry> getItemStockFromItemID(Integer facilityID,List<ItemStockExit> itemStockExitList){
		
		List<ItemStockEntry> itemStockList=new ArrayList<ItemStockEntry>();
		for (ItemStockExit itemStockExit : itemStockExitList) {
			// TODO : get category
			ItemMaster item=itemService.getItemMasterCatByID(itemStockExit.getItemID());
			List<ItemStockEntry> stockList=new ArrayList<ItemStockEntry>();
			String method=item.getItemCategory().getIssueType();
			Integer itemID=itemStockExit.getItemID();
			if(method.equalsIgnoreCase("First Expiry First Out")){
				stockList=getItemStockForStoreIDOrderByExpiryDate(facilityID, itemID);
			}else if(method.equalsIgnoreCase("Last in First Out")){
				stockList=getItemStockForStoreIDOrderByEntryDateAsc(facilityID, itemID);
			}else if(method.equalsIgnoreCase("First in First Out")){
				stockList=getItemStockForStoreIDOrderByEntryDateDesc(facilityID, itemID);
			}else {
				stockList=getItemStockForStoreIDOrderByEntryDateAsc(facilityID, itemID);
			}
			
			Integer totalQty=0;
			
			for(ItemStockEntry stock:stockList){
				totalQty=totalQty+stock.getQuantityInHand();
				itemStockList.add(stock);
				stock.setQuantity(stock.getQuantityInHand());
				if(totalQty>=itemStockExit.getQuantity()){
					stock.setQuantity(stock.getQuantityInHand()-totalQty+itemStockExit.getQuantity());
					break;
				}
				
			}
			if(totalQty<itemStockExit.getQuantity()){
				ItemStockEntry shortageStock=new ItemStockEntry();
				shortageStock.setItemID(itemID);
				shortageStock.setFacilityID(facilityID);
				shortageStock.setQuantity(itemStockExit.getQuantity()-totalQty);
				itemStockList.add(shortageStock);
			}
			
		}
		
		return itemStockList;
	}
}
