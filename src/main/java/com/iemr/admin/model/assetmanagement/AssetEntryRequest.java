package com.iemr.admin.model.assetmanagement;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;

import com.iemr.admin.data.assetmanagement.AssetUnit;

public class AssetEntryRequest {
	private Integer usrMappingId;
	private Integer assetCategoryId;
	private Integer manufacturerId;
	private Integer supplierId;
	private String invoiceNumber;
	private Date invoiceDate;
	private String purchaseOrderNumber;
	private String model;
	private Integer quantity;
	private BigDecimal totalPrice;
	private String remarks;
	private List<AssetUnit> units;

	public Integer getUsrMappingId() {
		return usrMappingId;
	}

	public void setUsrMappingId(Integer usrMappingId) {
		this.usrMappingId = usrMappingId;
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

	public String getRemarks() {
		return remarks;
	}

	public void setRemarks(String remarks) {
		this.remarks = remarks;
	}

	public List<AssetUnit> getUnits() {
		return units;
	}

	public void setUnits(List<AssetUnit> units) {
		this.units = units;
	}
}
