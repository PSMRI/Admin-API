package com.iemr.admin.data.assetmanagement;

import java.math.BigDecimal;
import java.sql.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "t_asset_entry")
public class AssetEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "AssetEntryID")
	private Integer assetEntryId;

	@Column(name = "AssetCategoryID", nullable = false)
	private Integer assetCategoryId;

	@Column(name = "ManufacturerID", nullable = false)
	private Integer manufacturerId;

	@Column(name = "SupplierID", nullable = false)
	private Integer supplierId;

	@Column(name = "InvoiceNumber", nullable = false)
	private String invoiceNumber;

	@Column(name = "InvoiceDate", nullable = false)
	private Date invoiceDate;

	@Column(name = "PurchaseOrderNumber")
	private String purchaseOrderNumber;

	@Column(name = "Model", nullable = false)
	private String model;

	@Column(name = "Quantity", nullable = false)
	private Integer quantity;

	@Column(name = "TotalPrice", nullable = false, precision = 14, scale = 2)
	private BigDecimal totalPrice;

	@Column(name = "PerItemRate", nullable = false, precision = 14, scale = 2)
	private BigDecimal perItemRate;

	@Column(name = "FacilityID", nullable = false)
	private Integer facilityId;

	@Column(name = "Remarks")
	private String remarks;

	@Column(name = "CreatedBy", nullable = false)
	private String createdBy;

	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private java.sql.Timestamp createdDate;

	public Integer getAssetEntryId() {
		return assetEntryId;
	}

	public void setAssetEntryId(Integer assetEntryId) {
		this.assetEntryId = assetEntryId;
	}

	public Integer getAssetCategoryId() {
		return assetCategoryId;
	}

	public void setAssetCategoryId(Integer assetCategoryId) {
		this.assetCategoryId = assetCategoryId;
	}

	public Integer getManufacturerId() {
		return manufacturerId;
	}

	public void setManufacturerId(Integer manufacturerId) {
		this.manufacturerId = manufacturerId;
	}

	public Integer getSupplierId() {
		return supplierId;
	}

	public void setSupplierId(Integer supplierId) {
		this.supplierId = supplierId;
	}

	public String getInvoiceNumber() {
		return invoiceNumber;
	}

	public void setInvoiceNumber(String invoiceNumber) {
		this.invoiceNumber = invoiceNumber;
	}

	public Date getInvoiceDate() {
		return invoiceDate;
	}

	public void setInvoiceDate(Date invoiceDate) {
		this.invoiceDate = invoiceDate;
	}

	public String getPurchaseOrderNumber() {
		return purchaseOrderNumber;
	}

	public void setPurchaseOrderNumber(String purchaseOrderNumber) {
		this.purchaseOrderNumber = purchaseOrderNumber;
	}

	public String getModel() {
		return model;
	}

	public void setModel(String model) {
		this.model = model;
	}

	public Integer getQuantity() {
		return quantity;
	}

	public void setQuantity(Integer quantity) {
		this.quantity = quantity;
	}

	public BigDecimal getTotalPrice() {
		return totalPrice;
	}

	public void setTotalPrice(BigDecimal totalPrice) {
		this.totalPrice = totalPrice;
	}

	public BigDecimal getPerItemRate() {
		return perItemRate;
	}

	public void setPerItemRate(BigDecimal perItemRate) {
		this.perItemRate = perItemRate;
	}

	public Integer getFacilityId() {
		return facilityId;
	}

	public void setFacilityId(Integer facilityId) {
		this.facilityId = facilityId;
	}

	public String getRemarks() {
		return remarks;
	}

	public void setRemarks(String remarks) {
		this.remarks = remarks;
	}

	public String getCreatedBy() {
		return createdBy;
	}

	public void setCreatedBy(String createdBy) {
		this.createdBy = createdBy;
	}

	public java.sql.Timestamp getCreatedDate() {
		return createdDate;
	}
}
