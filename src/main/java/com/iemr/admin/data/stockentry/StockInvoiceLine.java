package com.iemr.admin.data.stockentry;

import java.math.BigDecimal;
import java.sql.Date;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "t_stock_invoice_line")
public class StockInvoiceLine {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "StockInvoiceLineID")
	private Integer stockInvoiceLineId;

	@Column(name = "StockInvoiceID", nullable = false)
	private Integer stockInvoiceId;

	@Column(name = "ItemID", nullable = false)
	private Integer itemId;

	@Column(name = "Quantity", nullable = false)
	private Integer quantity;

	@Column(name = "PerItemCost", nullable = false, precision = 14, scale = 2)
	private BigDecimal perItemCost;

	@Column(name = "LineAmount", nullable = false, precision = 14, scale = 2)
	private BigDecimal lineAmount;

	@Column(name = "BatchNo")
	private String batchNo;

	@Column(name = "ExpiryDate")
	private Date expiryDate;

	@Column(name = "Deleted", nullable = false)
	private Boolean deleted;

	public Integer getStockInvoiceLineId() { return stockInvoiceLineId; }
	public void setStockInvoiceLineId(Integer stockInvoiceLineId) { this.stockInvoiceLineId = stockInvoiceLineId; }
	public Integer getStockInvoiceId() { return stockInvoiceId; }
	public void setStockInvoiceId(Integer stockInvoiceId) { this.stockInvoiceId = stockInvoiceId; }
	public Integer getItemId() { return itemId; }
	public void setItemId(Integer itemId) { this.itemId = itemId; }
	public Integer getQuantity() { return quantity; }
	public void setQuantity(Integer quantity) { this.quantity = quantity; }
	public BigDecimal getPerItemCost() { return perItemCost; }
	public void setPerItemCost(BigDecimal perItemCost) { this.perItemCost = perItemCost; }
	public BigDecimal getLineAmount() { return lineAmount; }
	public void setLineAmount(BigDecimal lineAmount) { this.lineAmount = lineAmount; }
	public String getBatchNo() { return batchNo; }
	public void setBatchNo(String batchNo) { this.batchNo = batchNo; }
	public Date getExpiryDate() { return expiryDate; }
	public void setExpiryDate(Date expiryDate) { this.expiryDate = expiryDate; }
	public Boolean getDeleted() { return deleted; }
	public void setDeleted(Boolean deleted) { this.deleted = deleted; }
}
