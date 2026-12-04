package com.iemr.admin.data.inventorymovement;

import java.sql.Timestamp;

import com.google.gson.GsonBuilder;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "t_inventory_audit")
public class InventoryAudit {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "AuditID")
	private Integer auditId;

	@Column(name = "EntityType", nullable = false)
	private String entityType;

	@Column(name = "EntityID")
	private Integer entityId;

	@Column(name = "Action", nullable = false)
	private String action;

	@Column(name = "OldValue", columnDefinition = "TEXT")
	private String oldValue;

	@Column(name = "NewValue", columnDefinition = "TEXT")
	private String newValue;

	@Column(name = "CreatedBy", nullable = false)
	private String createdBy;

	@Column(name = "CreatedDate", insertable = false, updatable = false)
	private Timestamp createdDate;

	private transient GsonBuilder outputMapper;

	public Integer getAuditId() { return auditId; }
	public void setAuditId(Integer auditId) { this.auditId = auditId; }
	public String getEntityType() { return entityType; }
	public void setEntityType(String entityType) { this.entityType = entityType; }
	public Integer getEntityId() { return entityId; }
	public void setEntityId(Integer entityId) { this.entityId = entityId; }
	public String getAction() { return action; }
	public void setAction(String action) { this.action = action; }
	public String getOldValue() { return oldValue; }
	public void setOldValue(String oldValue) { this.oldValue = oldValue; }
	public String getNewValue() { return newValue; }
	public void setNewValue(String newValue) { this.newValue = newValue; }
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
