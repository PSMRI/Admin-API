package com.iemr.admin.data.stockentry;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;

import com.google.gson.GsonBuilder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

@Entity
@Table(name = "t_stock_invoice")
public class StockInvoice {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "StockInvoiceID")
	private Integer stockInvoiceId;

	@Column(name = "EntryDate", nullable = false)
	private Date entryDate;

	@Column(name = "InvoiceDate", nullable = false)
	private Date invoiceDate;

	@Column(name = "ManufacturerID", nullable = false)
	private Integer manufacturerId;

	@Column(name = "SupplierID", nullable = false)
	private Integer supplierId;

	@Column(name = "InvoiceCost", nullable = false, precision = 14, scale = 2)
	private BigDecimal invoiceCost;

	@Column(name = "ItemClass", nullable = false)
	private String itemClass;

	@Column(name = "ReferenceNumber", nullable = false)
	private String referenceNumber;

	@Column(name = "InvoiceNumber", nullable = false)
	private String invoiceNumber;

	@Column(name = "PurchaseOrderNumber")
	private String purchaseOrderNumber;

	@Column(name = "FacilityID", nullable = false)
	private Integer facilityId;

	@Column(name = "ProviderServiceMapID")
	private Integer providerServiceMapId;

	@Column(name = "Status", nullable = false)
	private String status;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted;

	@Column(name = "CreatedBy", nullable = false)
	private String createdBy;

	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private Timestamp createdDate;

	@Transient
	private transient GsonBuilder outputMapper;

	public Integer getStockInvoiceId() { return stockInvoiceId; }
	public void setStockInvoiceId(Integer stockInvoiceId) { this.stockInvoiceId = stockInvoiceId; }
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
	public Integer getFacilityId() { return facilityId; }
	public void setFacilityId(Integer facilityId) { this.facilityId = facilityId; }
	public Integer getProviderServiceMapId() { return providerServiceMapId; }
	public void setProviderServiceMapId(Integer providerServiceMapId) { this.providerServiceMapId = providerServiceMapId; }
	public String getStatus() { return status; }
	public void setStatus(String status) { this.status = status; }
	public Boolean getDeleted() { return deleted; }
	public void setDeleted(Boolean deleted) { this.deleted = deleted; }
	public String getCreatedBy() { return createdBy; }
	public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
	public Timestamp getCreatedDate() { return createdDate; }

	@Override
	public String toString() {
		if (outputMapper == null) {
			outputMapper = new GsonBuilder();
		}
		return outputMapper.create().toJson(this);
	}
}
