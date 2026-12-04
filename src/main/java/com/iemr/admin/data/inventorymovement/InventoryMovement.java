package com.iemr.admin.data.inventorymovement;

import java.sql.Date;
import java.sql.Timestamp;

import com.google.gson.GsonBuilder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "t_inventory_movement")
public class InventoryMovement {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "MovementID")
	private Integer movementId;

	@Column(name = "MovementNumber", nullable = false)
	private String movementNumber;

	@Column(name = "MovementType", nullable = false)
	private String movementType;

	@Column(name = "MovementDate", nullable = false)
	private Date movementDate;

	@Column(name = "ReferenceNumber")
	private String referenceNumber;

	@Column(name = "FromFacilityID")
	private Integer fromFacilityId;

	@Column(name = "ToFacilityID")
	private Integer toFacilityId;

	@Column(name = "AgainstIndentID")
	private Integer againstIndentId;

	/** RECEIPT: the TRANSFER (MovementID) this receipt receives. */
	@Column(name = "AgainstMovementID")
	private Integer againstMovementId;

	@Column(name = "Status", nullable = false)
	private String status;

	@Column(name = "Remarks")
	private String remarks;

	@Column(name = "Reason")
	private String reason;

	@Column(name = "CampFacilityID")
	private Integer campFacilityId;

	@Column(name = "CreatedBy", nullable = false)
	private String createdBy;

	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private Timestamp createdDate;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted;

	/** Response only: indent this TRANSFER was saved / cancelled against. */
	@jakarta.persistence.Transient
	private Integer indentId;

	/** Response only: the indent's status after this TRANSFER was saved / cancelled. */
	@jakarta.persistence.Transient
	private String indentStatus;

	private transient GsonBuilder outputMapper;

	public Integer getIndentId() { return indentId; }
	public void setIndentId(Integer indentId) { this.indentId = indentId; }
	public String getIndentStatus() { return indentStatus; }
	public void setIndentStatus(String indentStatus) { this.indentStatus = indentStatus; }

	public Integer getMovementId() { return movementId; }
	public void setMovementId(Integer movementId) { this.movementId = movementId; }
	public String getMovementNumber() { return movementNumber; }
	public void setMovementNumber(String movementNumber) { this.movementNumber = movementNumber; }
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
	public String getStatus() { return status; }
	public void setStatus(String status) { this.status = status; }
	public String getRemarks() { return remarks; }
	public void setRemarks(String remarks) { this.remarks = remarks; }
	public String getReason() { return reason; }
	public void setReason(String reason) { this.reason = reason; }
	public Integer getCampFacilityId() { return campFacilityId; }
	public void setCampFacilityId(Integer campFacilityId) { this.campFacilityId = campFacilityId; }
	public String getCreatedBy() { return createdBy; }
	public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
	public Timestamp getCreatedDate() { return createdDate; }
	public Boolean getDeleted() { return deleted; }
	public void setDeleted(Boolean deleted) { this.deleted = deleted; }

	@Override
	public String toString() {
		if (outputMapper == null) {
			outputMapper = new GsonBuilder();
		}
		return outputMapper.create().toJson(this);
	}
}
