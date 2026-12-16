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
package com.iemr.admin.service.indent;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iemr.admin.data.indent.Indent;
import com.iemr.admin.data.indent.IndentItem;
import com.iemr.admin.repo.indent.IndentItemRepo;
import com.iemr.admin.repo.indent.IndentLookupDao;
import com.iemr.admin.repo.indent.IndentRepo;
import com.iemr.admin.utils.mapper.OutputMapper;

/**
 * Turns indents into API JSON: names, ageing, line display fields, approver-only
 * fields, and date-only fields (indentDate, requiredByDate) as yyyy-MM-dd.
 * Only transient fields are set on entities; nothing here is persisted.
 */
@Component
public class IndentViewBuilder {

	public enum View {
		/** Requesting store: no duplicate / supplier fields. */
		REQUESTER,
		/** Supplying store: duplicate flag, duplicate indent number / status, supplier stock. */
		APPROVER,
		/** Register viewers: header duplicate flag only. */
		VIEWER
	}

	static final List<String> AWAITING_ACTION = Arrays.asList(Indent.STATUS_SUBMITTED, Indent.STATUS_HOLD);

	private static final String[] DATE_ONLY_HEADER = { "indentDate" };
	private static final String[] DATE_ONLY_LINE = { "requiredByDate" };

	private final IndentLookupDao lookup;
	private final IndentItemRepo indentItemRepo;
	private final IndentRepo indentRepo;

	@Value("${inventory.indent.pending-alert-days:3}")
	private int pendingAlertDays;

	public IndentViewBuilder(IndentLookupDao lookup, IndentItemRepo indentItemRepo, IndentRepo indentRepo) {
		this.lookup = lookup;
		this.indentItemRepo = indentItemRepo;
		this.indentRepo = indentRepo;
	}

	public int getPendingAlertDays() {
		return pendingAlertDays;
	}

	public Timestamp alertCutoff() {
		return Timestamp.valueOf(LocalDateTime.now().minusDays(Math.max(pendingAlertDays, 0)));
	}

	/* ================================================================== */
	/* Enrichment */
	/* ================================================================== */

	/** Loads lines of the indents and enriches headers and lines. */
	public List<Indent> enrichWithLines(List<Indent> indents, View view) {
		if (indents.isEmpty()) {
			return indents;
		}
		Map<Integer, List<IndentItem>> byIndent = indentItemRepo
				.findByIndentIdInAndDeletedFalse(indents.stream().map(Indent::getIndentId).collect(Collectors.toList()))
				.stream().sorted(Comparator.comparing(IndentItem::getIndentItemId))
				.collect(Collectors.groupingBy(IndentItem::getIndentId, LinkedHashMap::new, Collectors.toList()));
		enrich(indents, byIndent, view);
		return indents;
	}

	public Indent enrichOne(Indent indent, List<IndentItem> lines, View view) {
		Map<Integer, List<IndentItem>> byIndent = new HashMap<>();
		byIndent.put(indent.getIndentId(), lines);
		List<Indent> one = new ArrayList<>();
		one.add(indent);
		enrich(one, byIndent, view);
		return indent;
	}

	/** Headers only (names + ageing), for list rows. */
	public void enrichHeaders(List<Indent> indents) {
		enrich(indents, new HashMap<>(), View.VIEWER);
	}

	private void enrich(List<Indent> indents, Map<Integer, List<IndentItem>> byIndent, View view) {
		Set<Integer> facilityIds = new HashSet<>();
		Set<Integer> itemIds = new HashSet<>();
		Set<Integer> assetIds = new HashSet<>();
		Set<Integer> userIds = new HashSet<>();
		Set<Integer> dupIndentIds = new HashSet<>();
		for (Indent i : indents) {
			facilityIds.add(i.getFromFacilityId());
			facilityIds.add(i.getToFacilityId());
			addUser(userIds, i.getSubmittedBy());
			addUser(userIds, i.getActionedBy());
			for (IndentItem li : byIndent.getOrDefault(i.getIndentId(), List.of())) {
				if (li.getItemId() != null) {
					itemIds.add(li.getItemId());
				}
				if (li.getAssetCategoryId() != null) {
					assetIds.add(li.getAssetCategoryId());
				}
				addUser(userIds, li.getActionedBy());
				if (li.getDuplicateOfIndentId() != null) {
					dupIndentIds.add(li.getDuplicateOfIndentId());
				}
			}
		}
		facilityIds.remove(null);
		Map<Integer, String> storeNames = lookup.findFacilityNames(facilityIds);
		Map<Integer, String> userNames = lookup.findUserFullNames(userIds);
		Map<Integer, Object[]> items = lookup.findItems(itemIds);
		Map<Integer, Object[]> assets = lookup.findAssetCategories(assetIds);
		Map<Integer, Indent> dupIndents = new HashMap<>();
		if (view == View.APPROVER && !dupIndentIds.isEmpty()) {
			indentRepo.findAllById(dupIndentIds).forEach(d -> dupIndents.put(d.getIndentId(), d));
		}
		LocalDateTime now = LocalDateTime.now();
		// Approver view: soonest-expiring batch of each item in the approver's store
		Map<Integer, Map<Integer, String[]>> earliest = new HashMap<>();
		if (view == View.APPROVER) {
			for (Indent i : indents) {
				Set<Integer> ids = new HashSet<>();
				for (IndentItem li : byIndent.getOrDefault(i.getIndentId(), List.of())) {
					if (li.getItemId() != null) {
						ids.add(li.getItemId());
					}
				}
				if (!ids.isEmpty() && i.getToFacilityId() != null) {
					earliest.computeIfAbsent(i.getToFacilityId(), k -> new HashMap<>())
							.putAll(lookup.findEarliestExpiry(i.getToFacilityId(), ids));
				}
			}
		}

		for (Indent i : indents) {
			i.setFromStoreName(storeNames.get(i.getFromFacilityId()));
			i.setToStoreName(storeNames.get(i.getToFacilityId()));
			i.setSubmittedByName(userName(userNames, i.getSubmittedBy()));
			i.setActionedByName(userName(userNames, i.getActionedBy()));
			applyAgeing(i, now);
			List<IndentItem> lines = byIndent.get(i.getIndentId());
			if (lines == null) {
				i.setItems(new ArrayList<>());
				continue;
			}
			for (IndentItem li : lines) {
				li.setActionedByName(userName(userNames, li.getActionedBy()));
				if (li.getItemId() != null) {
					li.setLineType(IndentItem.LINE_ITEM);
					Object[] r = items.get(li.getItemId());
					if (r != null) {
						li.setItemName((String) r[1]);
						li.setItemCode((String) r[2]);
						li.setItemClass(itemClassOf(IndentLookupDao.toBool(r[3])));
						li.setItemCategoryName((String) r[5]);
					}
				} else {
					li.setLineType(IndentItem.LINE_ASSET);
					Object[] r = assets.get(li.getAssetCategoryId());
					if (r != null) {
						li.setAssetType((String) r[1]);
						li.setAssetName((String) r[2]);
						li.setAssetCode((String) r[5]);
					}
				}
				if (li.getApprovedQty() != null && li.getApprovedQty() > 0) {
					int fulfilled = li.getFulfilledQty() == null ? 0 : li.getFulfilledQty();
					li.setPendingQty(Math.max(li.getApprovedQty() - fulfilled, 0));
				} else {
					li.setPendingQty(null);
				}
				if (view == View.APPROVER) {
					li.setSupplierAvailableStock(supplierStock(i.getToFacilityId(), li));
					String[] e = li.getItemId() == null ? null
							: earliest.getOrDefault(i.getToFacilityId(), Map.of()).get(li.getItemId());
					li.setEarliestExpiryBatchNo(e == null ? null : e[0]);
					li.setEarliestExpiryDate(e == null ? null : e[1]);
					Indent dup = dupIndents.get(li.getDuplicateOfIndentId());
					if (dup != null) {
						li.setDuplicateOfIndentNumber(dup.getIndentNumber());
						li.setDuplicateOfIndentStatus(dup.getStatus());
					}
				}
			}
			i.setItems(lines);
		}
	}

	/** Supplying store's usable stock for a line (non-expired items / active asset units). */
	public int supplierStock(Integer supplierFacilityId, IndentItem li) {
		if (li.getItemId() != null) {
			return lookup.getItemStock(supplierFacilityId, li.getItemId());
		}
		return lookup.getAssetStock(supplierFacilityId, li.getAssetCategoryId(), li.getAssetModel());
	}

	/**
	 * pendingDays: days since submit while Submitted / Hold; for other statuses
	 * days from submit to the approver's action. ageingDays: same value (kept for
	 * older clients). pendingAlert: Submitted / Hold beyond the alert days.
	 */
	public void applyAgeing(Indent i, LocalDateTime now) {
		i.setPendingAlert(Boolean.FALSE);
		if (i.getSubmittedDate() == null) {
			i.setPendingDays(null);
			i.setAgeingDays(null);
			return;
		}
		LocalDateTime submitted = i.getSubmittedDate().toLocalDateTime();
		long days;
		if (AWAITING_ACTION.contains(i.getStatus())) {
			days = ChronoUnit.DAYS.between(submitted, now);
			i.setPendingAlert(days >= pendingAlertDays);
		} else {
			LocalDateTime end = i.getActionedDate() != null ? i.getActionedDate().toLocalDateTime()
					: i.getCancelledDate() != null ? i.getCancelledDate().toLocalDateTime() : now;
			days = Math.max(ChronoUnit.DAYS.between(submitted, end), 0);
		}
		i.setPendingDays(days);
		i.setAgeingDays(days);
	}

	/* ================================================================== */
	/* JSON */
	/* ================================================================== */

	/** Full indent with lines. */
	public JsonObject toJson(Indent indent, View view) {
		JsonObject o = OutputMapper.gson().toJsonTree(indent).getAsJsonObject();
		dateOnly(o, DATE_ONLY_HEADER, indent.getIndentDate());
		if (view != View.APPROVER) {
			if (view == View.REQUESTER) {
				o.remove("possibleDuplicate");
			}
		}
		if (o.has("items") && o.get("items").isJsonArray()) {
			JsonArray arr = o.getAsJsonArray("items");
			List<IndentItem> lines = indent.getItems();
			for (int k = 0; k < arr.size(); k++) {
				JsonObject l = arr.get(k).getAsJsonObject();
				IndentItem li = lines.get(k);
				dateOnly(l, DATE_ONLY_LINE, li.getRequiredByDate());
				if (view != View.APPROVER) {
					l.remove("possibleDuplicate");
					l.remove("duplicateOfIndentId");
					l.remove("duplicateOfIndentNumber");
					l.remove("duplicateOfIndentStatus");
					l.remove("supplierAvailableStock");
					l.remove("earliestExpiryBatchNo");
					l.remove("earliestExpiryDate");
				}
				if (IndentItem.LINE_ITEM.equals(li.getLineType())) {
					for (String f : new String[] { "assetCategoryId", "assetType", "assetName", "assetCode",
							"assetModel" }) {
						l.remove(f);
					}
				} else {
					for (String f : new String[] { "itemId", "itemCode", "itemName", "itemClass",
							"itemCategoryName", "thresholdLevel", "belowThreshold" }) {
						l.remove(f);
					}
				}
			}
		}
		return o;
	}

	/** Header-only list row with line totals. */
	public JsonObject toRow(Indent indent, long[] totals, View view) {
		JsonObject o = OutputMapper.gson().toJsonTree(indent).getAsJsonObject();
		o.remove("items");
		dateOnly(o, DATE_ONLY_HEADER, indent.getIndentDate());
		if (view == View.REQUESTER) {
			o.remove("possibleDuplicate");
		}
		long[] t = totals == null ? new long[5] : totals;
		o.addProperty("lineCount", t[0]);
		o.addProperty("totalRequestedQty", t[1]);
		o.addProperty("totalApprovedQty", t[2]);
		o.addProperty("totalFulfilledQty", t[3]);
		o.addProperty("belowThresholdLines", t[4]);
		return o;
	}

	public static JsonObject page(long totalRecords, int pageNo, int pageSize, JsonArray rows) {
		JsonObject o = new JsonObject();
		o.addProperty("totalRecords", totalRecords);
		o.addProperty("pageNo", pageNo);
		o.addProperty("pageSize", pageSize);
		o.add("rows", rows);
		return o;
	}

	private static void dateOnly(JsonObject o, String[] fields, java.util.Date value) {
		for (String f : fields) {
			if (o.has(f)) {
				o.remove(f);
				o.addProperty(f, value == null ? null : new java.sql.Date(value.getTime()).toString());
			}
		}
	}

	/* ================================================================== */
	/* Helpers */
	/* ================================================================== */

	public static String itemClassOf(Boolean medical) {
		if (medical == null) {
			return null;
		}
		return medical ? "Medicines" : "Consumables";
	}

	public static Integer parseUserId(String s) {
		if (s == null) {
			return null;
		}
		try {
			return Integer.valueOf(s.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static void addUser(Collection<Integer> ids, String userIdText) {
		Integer id = parseUserId(userIdText);
		if (id != null) {
			ids.add(id);
		}
	}

	public static String userName(Map<Integer, String> names, String userIdText) {
		Integer id = parseUserId(userIdText);
		if (id == null) {
			return userIdText;
		}
		return names.getOrDefault(id, userIdText);
	}

	/** Convenience for callers building JSON arrays. */
	public static JsonArray array(List<? extends JsonElement> elements) {
		JsonArray arr = new JsonArray();
		elements.forEach(arr::add);
		return arr;
	}
}
