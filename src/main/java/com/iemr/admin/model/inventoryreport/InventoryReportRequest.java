package com.iemr.admin.model.inventoryreport;

import java.sql.Date;

public class InventoryReportRequest {
	private Integer usrMappingId;
	private Integer facilityId;
	private Integer itemId;
	private Date fromDate;
	private Date toDate;
	private String itemClass;

	public Integer getUsrMappingId() { return usrMappingId; }
	public void setUsrMappingId(Integer usrMappingId) { this.usrMappingId = usrMappingId; }
	public Integer getFacilityId() { return facilityId; }
	public void setFacilityId(Integer facilityId) { this.facilityId = facilityId; }
	public Integer getItemId() { return itemId; }
	public void setItemId(Integer itemId) { this.itemId = itemId; }
	public Date getFromDate() { return fromDate; }
	public void setFromDate(Date fromDate) { this.fromDate = fromDate; }
	public Date getToDate() { return toDate; }
	public void setToDate(Date toDate) { this.toDate = toDate; }
	public String getItemClass() { return itemClass; }
	public void setItemClass(String itemClass) { this.itemClass = itemClass; }
}
