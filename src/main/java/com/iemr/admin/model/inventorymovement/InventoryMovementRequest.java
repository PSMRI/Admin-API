package com.iemr.admin.model.inventorymovement;

import java.sql.Date;
import java.util.List;

public class InventoryMovementRequest {
	private Integer usrMappingId;
	private String movementType;
	private Date movementDate;
	private String referenceNumber;
	private Integer fromFacilityId;
	private Integer toFacilityId;
	private Integer againstIndentId;
	/** RECEIPT: MovementID of the TRANSFER being received (send it; used to block cancel after receipt). */
	private Integer againstMovementId;
	private Integer campFacilityId;
	private String status;
	private String remarks;
	private String reason;
	private List<InventoryMovementLineRequest> lines;

	public Integer getUsrMappingId() { return usrMappingId; }
	public void setUsrMappingId(Integer usrMappingId) { this.usrMappingId = usrMappingId; }
	public String getMovementType() { return movementType; }
	public void setMovementType(String movementType) { this.movementType = movementType; }
	public Date getMovementDate() { return movementDate; }
	public void setMovementDate(Date movementDate) { this.movementDate = movementDate; }
	public String getReferenceNumber() { return referenceNumber; }
	public void setReferenceNumber(String referenceNumber) { this.referenceNumber = referenceNumber; }
	public Integer getFromFacilityId() { return fromFacilityId; }
	public void setFromFacilityId(Integer fromFacilityId) { this.fromFacilityId = fromFacilityId; }
	public Integer getToFacilityId() { return toFacilityId; }
	public void setToFacilityId(Integer toFacilityId) { this.toFacilityId = toFacilityId; }
	public Integer getAgainstIndentId() { return againstIndentId; }
	public void setAgainstIndentId(Integer againstIndentId) { this.againstIndentId = againstIndentId; }
	public Integer getAgainstMovementId() { return againstMovementId; }
	public void setAgainstMovementId(Integer againstMovementId) { this.againstMovementId = againstMovementId; }
	public Integer getCampFacilityId() { return campFacilityId; }
	public void setCampFacilityId(Integer campFacilityId) { this.campFacilityId = campFacilityId; }
	public String getStatus() { return status; }
	public void setStatus(String status) { this.status = status; }
	public String getRemarks() { return remarks; }
	public void setRemarks(String remarks) { this.remarks = remarks; }
	public String getReason() { return reason; }
	public void setReason(String reason) { this.reason = reason; }
	public List<InventoryMovementLineRequest> getLines() { return lines; }
	public void setLines(List<InventoryMovementLineRequest> lines) { this.lines = lines; }

	public static class InventoryMovementLineRequest {
		/** TRANSFER against an indent: the indent line this transfer line fulfils. */
		private Integer indentItemId;
		private Integer itemId;
		private Integer assetId;
		private String batchNo;
		private Date expiryDate;
		private Integer requestedQuantity;
		private Integer approvedQuantity;
		private Integer transferredQuantity;
		private Integer actualQuantity;
		private Integer damagedQuantity;
		private Integer returnedQuantity;
		private Integer issuedQuantity;
		private String remarks;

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
		public String getRemarks() { return remarks; }
		public void setRemarks(String remarks) { this.remarks = remarks; }
	}
}
