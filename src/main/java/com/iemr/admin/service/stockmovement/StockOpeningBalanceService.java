/*
* AMRIT – Accessible Medical Records via Integrated Technology 
* Integrated EHR (Electronic Health Records) Solution 
*
* Copyright (C) "Piramal Swasthya Management and Research Institute" 
*
* This file is part of AMRIT.
*
* This program is free software: you can redistribute it and/or modify
* it under the terms of the GNU General Public License as published by
* the Free Software Foundation, either version 3 of the License, or
* (at your option) any later version.
*
* This program is distributed in the hope that it will be useful,
* but WITHOUT ANY WARRANTY; without even the implied warranty of
* MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
* GNU General Public License for more details.
*
* You should have received a copy of the GNU General Public License
* along with this program.  If not, see https://www.gnu.org/licenses/.
*/
package com.iemr.admin.service.stockmovement;

import static com.iemr.admin.service.stockmovement.StockSupport.integer;
import static com.iemr.admin.service.stockmovement.StockSupport.requireInt;
import static com.iemr.admin.service.stockmovement.StockSupport.requireStr;
import static com.iemr.admin.service.stockmovement.StockSupport.str;
import static com.iemr.admin.service.stockmovement.StockSupport.toInt;
import static com.iemr.admin.service.stockmovement.StockSupport.toIntOrZero;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonObject;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * STOP-681 (S5.2): opening balance of a store. Every store role enters the stock the store
 * already holds (item, batch, expiry, quantity; unit cost for National roles only). No
 * approval: the quantity goes into stock at once (t_itemstockentry + ledger OPENING_BALANCE).
 * One row per store + item + batch; a mistake is corrected by editing the row, which moves
 * the difference in or out of stock (ledger OPENING_ADJUST) and is written to the audit log
 * with the old and new value and the reason.
 * Assets (Jira answer: "included") come in on the same screen: category, model, manufacturer,
 * supplier when known, and one serial number per unit (warranty optional). They are saved as
 * asset entries marked EntrySource = OPENING_BALANCE (no invoice: the opening number stands in for
 * it) so the asset register, stock and indents see them. Asset units can be corrected (serial,
 * warranty) or removed with a reason, audited the same way.
 */
@Service
public class StockOpeningBalanceService {

	@PersistenceContext
	private EntityManager em;

	private final StockSupport support;

	public StockOpeningBalanceService(StockSupport support) {
		this.support = support;
	}

	/** POST inventory/openingBalance/save: lines [{itemID, batchNo, expiryDate, quantity, unitCost}], remarks. */
	@Transactional
	public Map<String, Object> save(StockContext ctx, JsonObject body) {
		requireTable();
		List<JsonObject> lines = StockSupport.array(body, "items");
		List<JsonObject> assets = StockSupport.array(body, "assets");
		if (lines.isEmpty() && assets.isEmpty()) {
			throw StockException.invalid("At least one item or asset line is required");
		}
		if (!assets.isEmpty()) {
			requireAssetColumns();
			validateAssets(assets);
		}
		Set<Integer> itemIds = new HashSet<>();
		lines.forEach(l -> itemIds.add(requireInt(l, "itemID")));
		Map<Integer, Object[]> items = itemIds.isEmpty() ? Map.of() : support.items(itemIds);
		Set<String> keys = new HashSet<>();
		String remarks = str(body, "remarks");
		// validate every line before anything is written
		for (int k = 0; k < lines.size(); k++) {
			JsonObject l = lines.get(k);
			Integer itemId = requireInt(l, "itemID");
			Object[] item = items.get(itemId);
			if (item == null || Boolean.TRUE.equals(item[3])) {
				throw StockException.invalid("Line " + (k + 1) + ": item " + itemId + " was not found or is inactive");
			}
			String batch = trim(str(l, "batchNo"));
			Date expiry = StockSupport.date(l, "expiryDate");
			boolean medicine = Boolean.TRUE.equals(item[1]);
			if (medicine && (batch == null || expiry == null)) {
				throw StockException.invalid("Line " + (k + 1) + ": Batch No. and Expiry Date are mandatory for " + item[0]);
			}
			if (expiry != null && expiry.toLocalDate().isBefore(LocalDate.now())) {
				throw StockException.invalid("Line " + (k + 1) + ": expiry date of " + item[0] + " has passed");
			}
			int qty = requireInt(l, "quantity");
			if (qty <= 0) {
				throw StockException.invalid("Line " + (k + 1) + ": quantity must be greater than zero");
			}
			BigDecimal cost = StockSupport.decimal(l, "unitCost");
			if (cost != null && cost.signum() < 0) {
				throw StockException.invalid("Line " + (k + 1) + ": unit cost cannot be negative");
			}
			String key = itemId + "|" + (batch == null ? "" : batch.toLowerCase());
			if (!keys.add(key)) {
				throw StockException.invalid("Line " + (k + 1) + ": " + item[0] + " batch " + (batch == null ? "-" : batch)
						+ " is entered twice");
			}
			if (existing(ctx.storeId, itemId, batch) != null) {
				throw StockException.invalid("Line " + (k + 1) + ": an opening balance for " + item[0] + " batch "
						+ (batch == null ? "-" : batch) + " already exists in this store; edit it instead");
			}
		}
		String number = support.nextNumber("OB", ctx);
		List<Map<String, Object>> saved = new ArrayList<>();
		for (JsonObject l : lines) {
			Integer itemId = requireInt(l, "itemID");
			String batch = trim(str(l, "batchNo"));
			Date expiry = StockSupport.date(l, "expiryDate");
			int qty = requireInt(l, "quantity");
			// cost is National-only (BRD 2.2.I); lower levels cannot enter what they cannot see
			BigDecimal cost = ctx.canViewPrice ? StockSupport.decimal(l, "unitCost") : null;
			em.createNativeQuery("INSERT INTO t_stock_opening_balance (OpeningNo, FacilityID, ItemID, BatchNo, "
					+ "ExpiryDate, Quantity, UnitCost, Remarks, Deleted, CreatedBy) VALUES (:n, :f, :i, :b, :e, :q, :c, :r, 0, :u)")
					.setParameter("n", number).setParameter("f", ctx.storeId).setParameter("i", itemId)
					.setParameter("b", batch).setParameter("e", expiry).setParameter("q", qty).setParameter("c", cost)
					.setParameter("r", remarks).setParameter("u", ctx.userName).executeUpdate();
			Integer id = support.lastInsertId();
			support.addStock(ctx.storeId, itemId, batch, expiry, qty, cost, "openingBalance", id, ctx.userName);
			support.ledger(ctx.storeId, itemId, batch, expiry, "OPENING_BALANCE", qty, 0, cost, "OPENING_BALANCE", id,
					number, ctx.userName);
			support.audit(ctx, "OPENING_BALANCE", id, "SAVE", null, "item " + itemId + " batch "
					+ (batch == null ? "-" : batch) + " qty " + qty + (expiry == null ? "" : " expiry " + expiry));
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("openingBalanceID", id);
			m.put("itemID", itemId);
			m.put("batchNo", batch);
			m.put("quantity", qty);
			saved.add(m);
		}
		List<Map<String, Object>> savedAssets = new ArrayList<>();
		for (JsonObject a : assets) {
			savedAssets.add(saveAsset(ctx, a, number, remarks));
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("openingNo", number);
		res.put("storeID", ctx.storeId);
		res.put("lines", saved);
		res.put("assets", savedAssets);
		return res;
	}

	/* ------------------------------ assets ------------------------------ */

	/** Asset line: {assetCategoryID, model, manufacturerID, supplierID?, quantity, unitCost?, units:[{serialNumber, warrantyUpTo?, itemsInsideBox?, remarks?}]}. */
	private void validateAssets(List<JsonObject> assets) {
		Set<String> serials = new HashSet<>();
		for (int k = 0; k < assets.size(); k++) {
			JsonObject a = assets.get(k);
			String n = "Asset line " + (k + 1) + ": ";
			Integer categoryId = requireInt(a, "assetCategoryID");
			if (count("SELECT COUNT(*) FROM m_asset_category WHERE AssetCategoryID = :id AND Deleted = 0 "
					+ "AND Status = 'Active'", categoryId) == 0) {
				throw StockException.invalid(n + "asset category " + categoryId + " was not found or is inactive");
			}
			if (trim(str(a, "model")) == null) {
				throw StockException.invalid(n + "model is required");
			}
			Integer manufacturerId = requireInt(a, "manufacturerID");
			if (count("SELECT COUNT(*) FROM m_manufacturer WHERE ManufacturerID = :id AND (Deleted IS NULL OR Deleted = 0)",
					manufacturerId) == 0) {
				throw StockException.invalid(n + "manufacturer " + manufacturerId + " was not found");
			}
			Integer supplierId = integer(a, "supplierID");
			if (supplierId != null && count("SELECT COUNT(*) FROM m_supplier WHERE SupplierID = :id AND (Deleted IS NULL "
					+ "OR Deleted = 0)", supplierId) == 0) {
				throw StockException.invalid(n + "supplier " + supplierId + " was not found");
			}
			int qty = requireInt(a, "quantity");
			List<JsonObject> units = StockSupport.array(a, "units");
			if (qty <= 0 || units.size() != qty) {
				throw StockException.invalid(n + "quantity must be at least 1 and one serial number is needed per unit");
			}
			BigDecimal cost = StockSupport.decimal(a, "unitCost");
			if (cost != null && cost.signum() < 0) {
				throw StockException.invalid(n + "unit cost cannot be negative");
			}
			for (JsonObject u : units) {
				String serial = trim(str(u, "serialNumber"));
				if (serial == null) {
					throw StockException.invalid(n + "serial number is required for every unit");
				}
				if (!serials.add(categoryId + "|" + serial.toLowerCase())) {
					throw StockException.invalid(n + "serial number " + serial + " is entered twice");
				}
				if (serialExists(categoryId, serial, null)) {
					throw StockException.invalid(n + "serial number " + serial + " already exists for this asset category");
				}
			}
		}
	}

	private Map<String, Object> saveAsset(StockContext ctx, JsonObject a, String number, String remarks) {
		Integer categoryId = requireInt(a, "assetCategoryID");
		int qty = requireInt(a, "quantity");
		BigDecimal cost = ctx.canViewPrice ? StockSupport.decimal(a, "unitCost") : null;
		BigDecimal rate = cost == null ? BigDecimal.ZERO : cost.setScale(2, java.math.RoundingMode.HALF_UP);
		em.createNativeQuery("INSERT INTO t_asset_entry (AssetCategoryID, ManufacturerID, SupplierID, InvoiceNumber, "
				+ "InvoiceDate, Model, Quantity, TotalPrice, PerItemRate, FacilityID, Remarks, CreatedBy, EntrySource) "
				+ "VALUES (:c, :m, :s, :n, CURDATE(), :model, :q, :t, :r, :f, :rem, :u, 'OPENING_BALANCE')")
				.setParameter("c", categoryId).setParameter("m", requireInt(a, "manufacturerID"))
				.setParameter("s", integer(a, "supplierID")).setParameter("n", number)
				.setParameter("model", trim(str(a, "model"))).setParameter("q", qty)
				.setParameter("t", rate.multiply(BigDecimal.valueOf(qty))).setParameter("r", rate)
				.setParameter("f", ctx.storeId).setParameter("rem", remarks).setParameter("u", ctx.userName)
				.executeUpdate();
		Integer entryId = support.lastInsertId();
		List<Integer> assetIds = new ArrayList<>();
		for (JsonObject u : StockSupport.array(a, "units")) {
			em.createNativeQuery("INSERT INTO t_asset_unit (AssetEntryID, AssetCategoryID, SerialNumber, WarrantyUpTo, "
					+ "ItemsInsideBox, Remarks, Status) VALUES (:e, :c, :s, :w, :b, :r, 'Active')").setParameter("e", entryId)
					.setParameter("c", categoryId).setParameter("s", trim(str(u, "serialNumber")))
					.setParameter("w", StockSupport.date(u, "warrantyUpTo")).setParameter("b", trim(str(u, "itemsInsideBox")))
					.setParameter("r", trim(str(u, "remarks"))).executeUpdate();
			assetIds.add(support.lastInsertId());
		}
		support.audit(ctx, "OPENING_BALANCE_ASSET", entryId, "SAVE", null, "asset category " + categoryId + " model "
				+ trim(str(a, "model")) + " qty " + qty);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("assetEntryID", entryId);
		m.put("assetCategoryID", categoryId);
		m.put("quantity", qty);
		m.put("assetIDs", assetIds);
		return m;
	}

	/**
	 * POST inventory/openingBalance/updateAsset: {assetID, serialNumber?, warrantyUpTo?, remove?, reason}.
	 * Corrects or removes an asset unit entered as opening balance; audited with the reason.
	 */
	@Transactional
	public Map<String, Object> updateAsset(StockContext ctx, JsonObject body) {
		requireAssetColumns();
		Integer assetId = requireInt(body, "assetID");
		String reason = requireStr(body, "reason").trim();
		List<?> rows = em.createNativeQuery("SELECT u.AssetID, e.FacilityID, u.AssetCategoryID, u.SerialNumber, "
				+ "u.WarrantyUpTo, u.Status, e.AssetEntryID FROM t_asset_unit u JOIN t_asset_entry e ON e.AssetEntryID = "
				+ "u.AssetEntryID WHERE u.AssetID = :id AND e.EntrySource = 'OPENING_BALANCE' FOR UPDATE")
				.setParameter("id", assetId).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Opening balance asset " + assetId + " was not found");
		}
		Object[] r = (Object[]) rows.get(0);
		if (!Objects.equals(toInt(r[1]), ctx.storeId)) {
			throw StockException.forbidden("This asset belongs to another store");
		}
		if (!"Active".equalsIgnoreCase((String) r[5])) {
			throw StockException.invalid("Asset " + assetId + " is " + r[5] + " and cannot be changed");
		}
		Integer categoryId = toInt(r[2]);
		String oldSerial = (String) r[3];
		Date oldWarranty = StockSupport.toDate(r[4]);
		boolean remove = StockSupport.bool(body, "remove", false);
		String oldValue = "serial " + oldSerial + (oldWarranty == null ? "" : " warranty " + oldWarranty);
		String newValue;
		if (remove) {
			em.createNativeQuery("UPDATE t_asset_unit SET Status = 'Removed', Remarks = :r WHERE AssetID = :id")
					.setParameter("r", reason).setParameter("id", assetId).executeUpdate();
			em.createNativeQuery("UPDATE t_asset_entry SET Quantity = Quantity - 1, TotalPrice = TotalPrice - PerItemRate "
					+ "WHERE AssetEntryID = :e AND Quantity > 0").setParameter("e", toInt(r[6])).executeUpdate();
			newValue = "removed - " + reason;
		} else {
			String serial = body.has("serialNumber") ? trim(str(body, "serialNumber")) : oldSerial;
			if (serial == null) {
				throw StockException.invalid("Serial number cannot be blank");
			}
			if (!serial.equalsIgnoreCase(oldSerial) && serialExists(categoryId, serial, assetId)) {
				throw StockException.invalid("Serial number " + serial + " already exists for this asset category");
			}
			Date warranty = body.has("warrantyUpTo") ? StockSupport.date(body, "warrantyUpTo") : oldWarranty;
			em.createNativeQuery("UPDATE t_asset_unit SET SerialNumber = :s, WarrantyUpTo = :w WHERE AssetID = :id")
					.setParameter("s", serial).setParameter("w", warranty).setParameter("id", assetId).executeUpdate();
			newValue = "serial " + serial + (warranty == null ? "" : " warranty " + warranty) + " - " + reason;
		}
		support.audit(ctx, "OPENING_BALANCE_ASSET", assetId, remove ? "REMOVE" : "UPDATE", oldValue, newValue);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("assetID", assetId);
		m.put("removed", remove);
		return m;
	}

	private List<Map<String, Object>> assetRows(Integer store) {
		if (!assetColumnsReady()) {
			return List.of();
		}
		List<?> rows = em.createNativeQuery("SELECT u.AssetID, e.InvoiceNumber, e.CreatedDate, c.AssetType, c.AssetName, "
				+ "e.Model, u.SerialNumber, u.WarrantyUpTo, u.Status, e.PerItemRate, e.CreatedBy, e.AssetCategoryID "
				+ "FROM t_asset_unit u JOIN t_asset_entry e ON e.AssetEntryID = u.AssetEntryID "
				+ "LEFT JOIN m_asset_category c ON c.AssetCategoryID = u.AssetCategoryID "
				+ "WHERE e.FacilityID = :f AND e.EntrySource = 'OPENING_BALANCE' ORDER BY c.AssetName, e.Model, u.SerialNumber")
				.setParameter("f", store).getResultList();
		List<Map<String, Object>> out = new ArrayList<>();
		for (Object o : rows) {
			Object[] a = (Object[]) o;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("assetID", toInt(a[0]));
			m.put("openingNo", a[1]);
			m.put("date", StockSupport.timestampStr(a[2]));
			m.put("assetType", a[3]);
			m.put("assetName", a[4]);
			m.put("model", a[5]);
			m.put("serialNumber", a[6]);
			m.put("warrantyUpTo", StockSupport.dateStr(a[7]));
			m.put("status", a[8]);
			m.put("unitCost", StockSupport.money(a[9]));
			m.put("createdBy", a[10]);
			m.put("assetCategoryID", toInt(a[11]));
			out.add(m);
		}
		return out;
	}

	private boolean serialExists(Integer categoryId, String serial, Integer exceptAssetId) {
		Query q = em.createNativeQuery("SELECT COUNT(*) FROM t_asset_unit WHERE AssetCategoryID = :c AND LOWER(SerialNumber) "
				+ "= LOWER(:s)" + (exceptAssetId == null ? "" : " AND AssetID <> :x")).setParameter("c", categoryId)
				.setParameter("s", serial);
		if (exceptAssetId != null) {
			q.setParameter("x", exceptAssetId);
		}
		return ((Number) q.getSingleResult()).intValue() > 0;
	}

	private int count(String sql, Integer id) {
		return ((Number) em.createNativeQuery(sql).setParameter("id", id).getSingleResult()).intValue();
	}

	private boolean assetColumnsReady() {
		Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = "
				+ "DATABASE() AND TABLE_NAME = 't_asset_entry' AND COLUMN_NAME = 'EntrySource'").getSingleResult();
		return n.intValue() > 0;
	}

	private void requireAssetColumns() {
		if (!assetColumnsReady()) {
			throw StockException.invalid("Assets in the opening balance need db/stock_opening_balance.sql "
					+ "(t_asset_entry.EntrySource, AMRIT-DB migration)");
		}
	}

	/**
	 * POST inventory/openingBalance/update: {openingBalanceID, quantity, expiryDate?, unitCost?, reason}.
	 * The difference to the old quantity goes into or out of stock; the change is audited.
	 */
	@Transactional
	public Map<String, Object> update(StockContext ctx, JsonObject body) {
		requireTable();
		Integer id = requireInt(body, "openingBalanceID");
		String reason = requireStr(body, "reason").trim();
		Object[] row = row(id, true);
		Integer store = toInt(row[1]);
		if (!Objects.equals(store, ctx.storeId)) {
			throw StockException.forbidden("This opening balance belongs to another store");
		}
		Integer itemId = toInt(row[2]);
		String batch = (String) row[3];
		Date oldExpiry = StockSupport.toDate(row[4]);
		int oldQty = toIntOrZero(row[5]);
		BigDecimal oldCost = StockSupport.money(row[6]);
		int qty = requireInt(body, "quantity");
		if (qty < 0) {
			throw StockException.invalid("Quantity cannot be negative");
		}
		Date expiry = body.has("expiryDate") ? StockSupport.date(body, "expiryDate") : oldExpiry;
		BigDecimal cost = ctx.canViewPrice && body.has("unitCost") ? StockSupport.decimal(body, "unitCost") : oldCost;
		int delta = qty - oldQty;
		String number = (String) row[7];
		if (delta > 0) {
			support.addStock(store, itemId, batch, expiry, delta, cost, "openingBalance", id, ctx.userName);
			support.ledger(store, itemId, batch, expiry, "OPENING_ADJUST", delta, 0, cost, "OPENING_BALANCE", id, number,
					ctx.userName);
		} else if (delta < 0) {
			StockSupport.Taken tk = support.takeStock(store, itemId, batch, -delta, "Opening balance correction");
			support.ledger(store, itemId, batch, tk.expiryDate, "OPENING_ADJUST", 0, -delta, tk.unitCost, "OPENING_BALANCE",
					id, number, ctx.userName);
		}
		if (!Objects.equals(oldExpiry, expiry)) {
			// keep the stock rows of this batch on the corrected expiry
			Query u = em.createNativeQuery("UPDATE t_itemstockentry SET ExpiryDate = :e WHERE FacilityID = :f "
					+ "AND ItemID = :i AND " + (batch == null ? "BatchNo IS NULL" : "BatchNo = :b")
					+ " AND EntryType = 'openingBalance' AND EntryTypeID = :id").setParameter("e", expiry)
					.setParameter("f", store).setParameter("i", itemId).setParameter("id", id);
			if (batch != null) {
				u.setParameter("b", batch);
			}
			u.executeUpdate();
		}
		em.createNativeQuery("UPDATE t_stock_opening_balance SET Quantity = :q, ExpiryDate = :e, UnitCost = :c, "
				+ "ModifiedBy = :u, LastModDate = CURRENT_TIMESTAMP WHERE OpeningBalanceID = :id").setParameter("q", qty)
				.setParameter("e", expiry).setParameter("c", cost).setParameter("u", ctx.userName).setParameter("id", id)
				.executeUpdate();
		support.audit(ctx, "OPENING_BALANCE", id, "UPDATE",
				"qty " + oldQty + (oldExpiry == null ? "" : " expiry " + oldExpiry),
				"qty " + qty + (expiry == null ? "" : " expiry " + expiry) + " - " + reason);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("openingBalanceID", id);
		m.put("oldQuantity", oldQty);
		m.put("quantity", qty);
		m.put("stockChange", delta);
		return m;
	}

	/** POST inventory/openingBalance/list: the store's opening balance lines (own location and below). */
	@Transactional(readOnly = true)
	public Map<String, Object> list(StockContext ctx, JsonObject body) {
		requireTable();
		Integer facilityId = integer(body, "facilityID");
		Integer store = facilityId == null ? ctx.storeId : facilityId;
		if (store == null) {
			throw StockException.invalid("facilityID is mandatory for a user without a store");
		}
		support.requireVisible(ctx, store, "Store " + store);
		Query q = em.createNativeQuery("SELECT o.OpeningBalanceID, o.OpeningNo, o.CreatedDate, o.ItemID, TRIM(i.ItemName), "
				+ "i.IsMedical, o.BatchNo, o.ExpiryDate, o.Quantity, o.UnitCost, o.Remarks, o.CreatedBy, o.ModifiedBy, "
				+ "o.LastModDate FROM t_stock_opening_balance o LEFT JOIN m_item i ON i.ItemID = o.ItemID "
				+ "WHERE o.FacilityID = :f AND (o.Deleted IS NULL OR o.Deleted = 0) ORDER BY TRIM(i.ItemName), o.BatchNo")
				.setParameter("f", store);
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Object r : q.getResultList()) {
			Object[] a = (Object[]) r;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("openingBalanceID", toInt(a[0]));
			m.put("openingNo", a[1]);
			m.put("date", StockSupport.timestampStr(a[2]));
			m.put("itemID", toInt(a[3]));
			m.put("itemName", a[4]);
			m.put("itemClass", Boolean.TRUE.equals(StockSupport.toBool(a[5])) ? "Medicines" : "Consumables");
			m.put("batchNo", a[6]);
			m.put("expiryDate", StockSupport.dateStr(a[7]));
			m.put("quantity", toIntOrZero(a[8]));
			if (ctx.canViewPrice) {
				m.put("unitCost", StockSupport.money(a[9]));
			}
			m.put("remarks", a[10]);
			m.put("createdBy", a[11]);
			m.put("modifiedBy", a[12]);
			m.put("modifiedDate", StockSupport.timestampStr(a[13]));
			rows.add(m);
		}
		Map<String, Object> res = new LinkedHashMap<>();
		res.put("facilityID", store);
		res.put("canViewPrice", ctx.canViewPrice);
		res.put("rows", rows);
		List<Map<String, Object>> assets = assetRows(store);
		if (!ctx.canViewPrice) {
			assets.forEach(m -> m.remove("unitCost"));
		}
		res.put("assets", assets);
		return res;
	}

	/* ------------------------------------------------------------------ */

	private Integer existing(Integer store, Integer itemId, String batch) {
		Query q = em.createNativeQuery("SELECT OpeningBalanceID FROM t_stock_opening_balance WHERE FacilityID = :f "
				+ "AND ItemID = :i AND " + (batch == null ? "BatchNo IS NULL" : "LOWER(BatchNo) = LOWER(:b)")
				+ " AND (Deleted IS NULL OR Deleted = 0)").setParameter("f", store).setParameter("i", itemId);
		if (batch != null) {
			q.setParameter("b", batch);
		}
		List<?> rows = q.getResultList();
		return rows.isEmpty() ? null : toInt(rows.get(0));
	}

	/** [OpeningBalanceID, FacilityID, ItemID, BatchNo, ExpiryDate, Quantity, UnitCost, OpeningNo]; FOR UPDATE when locking. */
	private Object[] row(Integer id, boolean lock) {
		List<?> rows = em.createNativeQuery("SELECT OpeningBalanceID, FacilityID, ItemID, BatchNo, ExpiryDate, Quantity, "
				+ "UnitCost, OpeningNo FROM t_stock_opening_balance WHERE OpeningBalanceID = :id AND (Deleted IS NULL "
				+ "OR Deleted = 0)" + (lock ? " FOR UPDATE" : "")).setParameter("id", id).getResultList();
		if (rows.isEmpty()) {
			throw StockException.invalid("Opening balance " + id + " was not found");
		}
		return (Object[]) rows.get(0);
	}

	private void requireTable() {
		Number n = (Number) em.createNativeQuery("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = "
				+ "DATABASE() AND TABLE_NAME = 't_stock_opening_balance'").getSingleResult();
		if (n.intValue() == 0) {
			throw StockException.invalid("Opening balance needs the t_stock_opening_balance table: run "
					+ "db/stock_opening_balance.sql (AMRIT-DB migration)");
		}
	}

	private static String trim(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}
}
