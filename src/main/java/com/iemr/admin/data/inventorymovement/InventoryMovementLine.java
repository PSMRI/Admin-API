package com.iemr.admin.data.inventorymovement;

import java.math.BigDecimal;
import java.sql.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "t_inventory_movement_line")
public class InventoryMovementLine {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "MovementLineID")
	private Integer movementLineId;

	@Column(name = "MovementID", nullable = false)
	private Integer movementId;

	/** TRANSFER against an indent: t_indent_item.IndentItemID this line fulfils. */
	@Column(name = "IndentItemID")
	private Integer indentItemId;

	@Column(name = "ItemID")
	private Integer itemId;

	@Column(name = "AssetID")
	private Integer assetId;

	@Column(name = "BatchNo")
	private String batchNo;

	@Column(name = "ExpiryDate")
	private Date expiryDate;

	@Column(name = "RequestedQuantity")
	private Integer requestedQuantity;

	@Column(name = "ApprovedQuantity")
	private Integer approvedQuantity;

	@Column(name = "TransferredQuantity")
	private Integer transferredQuantity;

	@Column(name = "ActualQuantity")
	private Integer actualQuantity;

	@Column(name = "DamagedQuantity")
	private Integer damagedQuantity;

	@Column(name = "ReturnedQuantity")
	private Integer returnedQuantity;

	@Column(name = "IssuedQuantity")
	private Integer issuedQuantity;

	@Column(name = "UnitCost", precision = 14, scale = 2)
	private BigDecimal unitCost;

	@Column(name = "Remarks")
	private String remarks;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted;

	public Integer getMovementLineId() { return movementLineId; }
	public void setMovementLineId(Integer movementLineId) { this.movementLineId = movementLineId; }
	public Integer getMovementId() { return movementId; }
	public void setMovementId(Integer movementId) { this.movementId = movementId; }
	public Integer getIndentItemId() { return indentItemId; }
	public void setIndentItemId(Integer indentItemId) { this.indentItemId = indentItemId; }
	public Integer getItemId() { return itemId; }
	public void setItemId(Integer itemId) { this.itemId = itemId; }
	public Integer getAssetId() { return assetId; }
	public void setAssetId(Integer assetId) { this.assetId = assetId; }
	public String getBatchNo() { return batchNo; }
	public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
	public Date getExpiryDate() { return expiryDate; }
	public void setExpiryDate(Date expiryDate) { this.expiryDate = expiryDate; }
	public Integer getRequestedQuantity() { return requestedQuantity; }
	public void setRequestedQuantity(Integer requestedQuantity) { this.requestedQuantity = requestedQuantity; }
	public Integer getApprovedQuantity() { return approvedQuantity; }
	public void setApprovedQuantity(Integer approvedQuantity) { this.approvedQuantity = approvedQuantity; }
	public Integer getTransferredQuantity() { return transferredQuantity; }
	public void setTransferredQuantity(Integer transferredQuantity) { this.transferredQuantity = transferredQuantity; }
	public Integer getActualQuantity() { return actualQuantity; }
	public void setActualQuantity(Integer actualQuantity) { this.actualQuantity = actualQuantity; }
	public Integer getDamagedQuantity() { return damagedQuantity; }
	public void setDamagedQuantity(Integer damagedQuantity) { this.damagedQuantity = damagedQuantity; }
	public Integer getReturnedQuantity() { return returnedQuantity; }
	public void setReturnedQuantity(Integer returnedQuantity) { this.returnedQuantity = returnedQuantity; }
	public Integer getIssuedQuantity() { return issuedQuantity; }
	public void setIssuedQuantity(Integer issuedQuantity) { this.issuedQuantity = issuedQuantity; }
	public BigDecimal getUnitCost() { return unitCost; }
	public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }
	public String getRemarks() { return remarks; }
	public void setRemarks(String remarks) { this.remarks = remarks; }
	public Boolean getDeleted() { return deleted; }
	public void setDeleted(Boolean deleted) { this.deleted = deleted; }
}
