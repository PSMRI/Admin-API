package com.iemr.admin.data.assetmanagement;

import java.sql.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "t_asset_unit")
public class AssetUnit {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "AssetID")
	private Integer assetId;

	@Column(name = "AssetEntryID", nullable = false)
	private Integer assetEntryId;

	@Column(name = "AssetCategoryID", nullable = false)
	private Integer assetCategoryId;

	@Column(name = "SerialNumber", nullable = false)
	private String serialNumber;

	@Column(name = "WarrantyUpTo")
	private Date warrantyUpTo;

	@Column(name = "ItemsInsideBox")
	private String itemsInsideBox;

	@Column(name = "Remarks")
	private String remarks;

	@Column(name = "Status", nullable = false)
	private String status;

	public Integer getAssetId() {
		return assetId;
	}

	public void setAssetId(Integer assetId) {
		this.assetId = assetId;
	}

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

	public String getSerialNumber() {
		return serialNumber;
	}

	public void setSerialNumber(String serialNumber) {
		this.serialNumber = serialNumber;
	}

	public Date getWarrantyUpTo() {
		return warrantyUpTo;
	}

	public void setWarrantyUpTo(Date warrantyUpTo) {
		this.warrantyUpTo = warrantyUpTo;
	}

	public String getItemsInsideBox() {
		return itemsInsideBox;
	}

	public void setItemsInsideBox(String itemsInsideBox) {
		this.itemsInsideBox = itemsInsideBox;
	}

	public String getRemarks() {
		return remarks;
	}

	public void setRemarks(String remarks) {
		this.remarks = remarks;
	}

	public String getStatus() {
		return status;
	}

	public void setStatus(String status) {
		this.status = status;
	}
}
