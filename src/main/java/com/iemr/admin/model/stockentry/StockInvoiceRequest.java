package com.iemr.admin.model.stockentry;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;

public class StockInvoiceRequest {

	private Integer usrMappingId;
	private Date entryDate;
	private Date invoiceDate;
	private Integer manufacturerId;
	private Integer supplierId;
	private BigDecimal invoiceCost;
	private String itemClass;
	private String referenceNumber;
	private String invoiceNumber;
	private String purchaseOrderNumber;
	private List<StockInvoiceLineRequest> lines;

	public Integer getUsrMappingId() { return usrMappingId; }
	public void setUsrMappingId(Integer usrMappingId) { this.usrMappingId = usrMappingId; }
	public Date getEntryDate() { return entryDate; }
	public void setEntryDate(Date entryDate) { this.entryDate = entryDate; }
	public Date getInvoiceDate() { return invoiceDate; }
	public void setInvoiceDate(Date invoiceDate) { this.invoiceDate = invoiceDate; }
	public Integer getManufacturerId() { return manufacturerId; }
	public void setManufacturerId(Integer manufacturerId) { this.manufacturerId = manufacturerId; }
	public Integer getSupplierId() { return supplierId; }
	public void setSupplierId(Integer supplierId) { this.supplierId = supplierId; }
	public BigDecimal getInvoiceCost() { return invoiceCost; }
	public void setInvoiceCost(BigDecimal invoiceCost) { this.invoiceCost = invoiceCost; }
	public String getItemClass() { return itemClass; }
	public void setItemClass(String itemClass) { this.itemClass = itemClass; }
	public String getReferenceNumber() { return referenceNumber; }
	public void setReferenceNumber(String referenceNumber) { this.referenceNumber = referenceNumber; }
	public String getInvoiceNumber() { return invoiceNumber; }
	public void setInvoiceNumber(String invoiceNumber) { this.invoiceNumber = invoiceNumber; }
	public String getPurchaseOrderNumber() { return purchaseOrderNumber; }
	public void setPurchaseOrderNumber(String purchaseOrderNumber) { this.purchaseOrderNumber = purchaseOrderNumber; }
	public List<StockInvoiceLineRequest> getLines() { return lines; }
	public void setLines(List<StockInvoiceLineRequest> lines) { this.lines = lines; }

	public static class StockInvoiceLineRequest {
		private Integer itemId;
		private Integer quantity;
		private BigDecimal perItemCost;
		private String batchNo;
		private Date expiryDate;

		public Integer getItemId() { return itemId; }
		public void setItemId(Integer itemId) { this.itemId = itemId; }
		public Integer getQuantity() { return quantity; }
		public void setQuantity(Integer quantity) { this.quantity = quantity; }
		public BigDecimal getPerItemCost() { return perItemCost; }
		public void setPerItemCost(BigDecimal perItemCost) { this.perItemCost = perItemCost; }
		/** Optional line amount (E3); when set it is stored as is, rounded to 2 decimals. */
		private BigDecimal lineAmount;
		public BigDecimal getLineAmount() { return lineAmount; }
		public void setLineAmount(BigDecimal lineAmount) { this.lineAmount = lineAmount; }
		public String getBatchNo() { return batchNo; }
		public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
		public Date getExpiryDate() { return expiryDate; }
		public void setExpiryDate(Date expiryDate) { this.expiryDate = expiryDate; }
	}
}
