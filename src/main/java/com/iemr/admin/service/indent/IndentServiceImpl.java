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

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iemr.admin.data.indent.Indent;
import com.iemr.admin.data.indent.IndentItem;
import com.iemr.admin.data.indent.IndentStatusHistory;
import com.iemr.admin.model.indent.IndentActionRequest;
import com.iemr.admin.model.indent.IndentCancelRequest;
import com.iemr.admin.model.indent.IndentFieldError;
import com.iemr.admin.model.indent.IndentListFilter;
import com.iemr.admin.model.indent.IndentSaveRequest;
import com.iemr.admin.model.indent.IndentTransferCheck;
import com.iemr.admin.repo.indent.IndentItemRepo;
import com.iemr.admin.repo.indent.IndentLookupDao;
import com.iemr.admin.repo.indent.IndentRegisterDao;
import com.iemr.admin.repo.indent.IndentRepo;
import com.iemr.admin.repo.indent.IndentStatusHistoryRepo;
import com.iemr.admin.service.indent.IndentAccess.StoreContext;
import com.iemr.admin.service.indent.IndentViewBuilder.View;
import com.iemr.admin.utils.mapper.OutputMapper;

@Service
public class IndentServiceImpl implements IndentService {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	/** Header statuses that count as "open" for duplicate detection. */
	private static final List<String> OPEN_STATUSES = Arrays.asList(Indent.STATUS_SUBMITTED, Indent.STATUS_APPROVED,
			Indent.STATUS_PARTIALLY_APPROVED, Indent.STATUS_HOLD);

	private static final List<String> AWAITING_ACTION = IndentViewBuilder.AWAITING_ACTION;

	private static final List<String> TRANSFERABLE = Arrays.asList(Indent.STATUS_APPROVED,
			Indent.STATUS_PARTIALLY_APPROVED);

	static final List<String> ALL_STATUSES = Arrays.asList(Indent.STATUS_DRAFT, Indent.STATUS_SUBMITTED,
			Indent.STATUS_APPROVED, Indent.STATUS_PARTIALLY_APPROVED, Indent.STATUS_REJECTED, Indent.STATUS_HOLD,
			Indent.STATUS_FULFILLED, Indent.STATUS_CANCELLED);

	static final List<String> NON_DRAFT_STATUSES = ALL_STATUSES.subList(1, ALL_STATUSES.size());

	private static final int MAX_LINES = 200;
	static final int DEFAULT_PAGE_SIZE = 20;
	static final int MAX_PAGE_SIZE = 100;

	@Autowired
	private IndentRepo indentRepo;

	@Autowired
	private IndentItemRepo indentItemRepo;

	@Autowired
	private IndentStatusHistoryRepo historyRepo;

	@Autowired
	private IndentLookupDao lookup;

	@Autowired
	private IndentRegisterDao listDao;

	@Autowired
	private IndentAccess access;

	@Autowired
	private IndentViewBuilder views;

	/**
	 * Asset indents can be raised only when asset transfers exist (the movement API
	 * does not accept them yet), otherwise they could never reach Fulfilled.
	 */
	@Value("${inventory.indent.assets-enabled:false}")
	private boolean assetsEnabled;

	/* ================================================================== */
	/* 1-5. Raise Indent screen helpers */
	/* ================================================================== */

	@Override
	@Transactional(readOnly = true)
	public String getFormDefaults(Integer userId, Integer usrMappingId) {
		StoreContext store = access.resolveStore(userId, usrMappingId);
		JsonObject out = new JsonObject();
		out.addProperty("indentDate", LocalDate.now().toString());
		out.addProperty("usrMappingId", store.usrMappingId);
		out.addProperty("roleId", store.roleId);
		out.addProperty("roleName", store.roleName);
		out.addProperty("fromFacilityId", store.facilityId);
		out.addProperty("fromStoreName", store.facilityName);
		if (store.parentFacilityId != null) {
			Object[] parent = lookup.findFacility(store.parentFacilityId);
			out.addProperty("toFacilityId", store.parentFacilityId);
			out.addProperty("toStoreName", parent == null ? null : (String) parent[1]);
		} else {
			out.add("toFacilityId", null);
			out.add("toStoreName", null);
		}
		out.addProperty("storeManagerId", store.storeManagerId);
		out.addProperty("storeManagerName", store.storeManagerName);
		out.addProperty("canRaiseIndent", store.canRaiseIndent());
		out.addProperty("canApprove", store.approver);
		out.addProperty("canTransfer", store.approver);
		out.addProperty("canViewPrice", store.canViewPrice);
		if (!store.canRaiseIndent()) {
			out.addProperty("canRaiseIndentReason", !store.requester
					? "Only a Block / TU Store User or a District / State Store Manager can raise an indent"
					: "Top-level store has no store above it");
		}
		JsonArray types = new JsonArray();
		types.add(Indent.TYPE_CONSUMABLES_MEDICINES);
		if (assetsEnabled) {
			types.add(Indent.TYPE_ASSETS);
		}
		out.add("indentTypes", types);
		out.addProperty("assetIndentsEnabled", assetsEnabled);
		out.addProperty("pendingAlertDays", views.getPendingAlertDays());
		return out.toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String getMyStores(Integer userId) {
		JsonArray arr = new JsonArray();
		for (StoreContext c : access.resolveAllStores(userId)) {
			JsonObject o = new JsonObject();
			o.addProperty("usrMappingId", c.usrMappingId);
			o.addProperty("facilityId", c.facilityId);
			o.addProperty("storeName", c.facilityName);
			o.addProperty("parentFacilityId", c.parentFacilityId);
			o.addProperty("roleId", c.roleId);
			o.addProperty("roleName", c.roleName);
			o.addProperty("canRaiseIndent", c.canRaiseIndent());
			o.addProperty("canApprove", c.approver);
			o.addProperty("canTransfer", c.approver);
			o.addProperty("canViewPrice", c.canViewPrice);
			arr.add(o);
		}
		if (arr.size() > 0) {
			Set<Integer> parents = new HashSet<>();
			arr.forEach(e -> {
				if (!e.getAsJsonObject().get("parentFacilityId").isJsonNull()) {
					parents.add(e.getAsJsonObject().get("parentFacilityId").getAsInt());
				}
			});
			Map<Integer, String> names = lookup.findFacilityNames(parents);
			arr.forEach(e -> {
				JsonObject o = e.getAsJsonObject();
				o.addProperty("parentStoreName", o.get("parentFacilityId").isJsonNull() ? null
						: names.get(o.get("parentFacilityId").getAsInt()));
			});
		}
		return arr.toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String getItemCategories(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			String itemClass) {
		StoreContext ctx = itemStore(userId, usrMappingId, serviceId, fromFacilityId);
		Boolean isMedical = parseItemClass(itemClass);
		JsonArray arr = new JsonArray();
		for (Object[] r : lookup.findItemCategories(itemPsms(ctx), isMedical)) {
			long med = r[3] == null ? 0 : ((Number) r[3]).longValue();
			long nonMed = r[4] == null ? 0 : ((Number) r[4]).longValue();
			String cls = isMedical != null ? IndentViewBuilder.itemClassOf(isMedical)
					: med > 0 && nonMed == 0 ? "Medicines" : nonMed > 0 && med == 0 ? "Consumables" : null;
			JsonObject o = new JsonObject();
			o.addProperty("itemCategoryId", IndentLookupDao.toInt(r[0]));
			o.addProperty("itemCategoryName", (String) r[1]);
			o.addProperty("itemCategoryCode", (String) r[2]);
			o.addProperty("itemClass", cls);
			arr.add(o);
		}
		return arr.toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String getAssetTypes(Integer userId) {
		JsonArray arr = new JsonArray();
		for (String t : lookup.findAssetTypes()) {
			JsonObject o = new JsonObject();
			o.addProperty("assetType", t);
			arr.add(o);
		}
		return arr.toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String searchItems(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			String itemClass, Integer itemCategoryId, String search) {
		StoreContext store = itemStore(userId, usrMappingId, serviceId, fromFacilityId);
		Boolean isMedical = parseItemClass(itemClass);
		List<JsonObject> list = new ArrayList<>();
		for (Object[] r : lookup.searchItemsForStore(store.facilityId, itemPsms(store), isMedical, itemCategoryId,
				search)) {
			JsonObject o = new JsonObject();
			int stock = IndentLookupDao.toIntOrZero(r[6]);
			Integer threshold = IndentLookupDao.toInt(r[7]);
			o.addProperty("itemId", IndentLookupDao.toInt(r[0]));
			o.addProperty("itemName", (String) r[1]);
			o.addProperty("itemCode", (String) r[2]);
			o.addProperty("itemClass", IndentViewBuilder.itemClassOf(IndentLookupDao.toBool(r[3])));
			o.addProperty("itemCategoryId", IndentLookupDao.toInt(r[4]));
			o.addProperty("itemCategoryName", (String) r[5]);
			o.addProperty("currentStock", stock);
			o.addProperty("thresholdLevel", threshold);
			o.addProperty("belowThreshold", threshold != null && stock < threshold);
			list.add(o);
		}
		// below-threshold items first so the screen can highlight them on top
		list.sort(Comparator.comparing((JsonObject o) -> !o.get("belowThreshold").getAsBoolean()));
		return IndentViewBuilder.array(list).toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String searchAssets(Integer userId, Integer usrMappingId, String assetType, String search) {
		StoreContext store = lookupStore(userId, usrMappingId);
		List<Object[]> rows = lookup.searchAssetsForStore(store.facilityId, assetType, search);
		Map<Integer, List<String>> models = lookup
				.findAssetModels(rows.stream().map(r -> IndentLookupDao.toInt(r[0])).collect(Collectors.toList()));
		Gson gson = new Gson();
		JsonArray arr = new JsonArray();
		for (Object[] r : rows) {
			Integer id = IndentLookupDao.toInt(r[0]);
			JsonObject o = new JsonObject();
			o.addProperty("assetCategoryId", id);
			o.addProperty("assetType", (String) r[1]);
			o.addProperty("assetCode", (String) r[2]);
			o.addProperty("assetName", (String) r[3]);
			o.addProperty("currentStock", IndentLookupDao.toIntOrZero(r[4]));
			o.add("models", gson.toJsonTree(models.getOrDefault(id, new ArrayList<>())));
			arr.add(o);
		}
		return arr.toString();
	}

	/**
	 * Store for the catalogue lookups (item categories, item search, asset search). These
	 * are master data, so a user with no store mapping still gets the full catalogue: the
	 * context then has no facility (stock shows 0) and no service filter. A usrMappingId
	 * that does not belong to the user is still refused.
	 */
	/**
	 * Store whose service line (m_facility.ProviderServiceMapID) and stock the item pickers use.
	 * Admin screens send fromFacilityId = the adminHierarchy store they raise from; it must be
	 * one of the caller's hierarchy stores (or their Inventory mapping store).
	 */
	private StoreContext itemStore(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId) {
		if (fromFacilityId == null) {
			return lookupStore(userId, usrMappingId);
		}
		boolean own = access.hierarchyStoreIds(userId, serviceId).contains(fromFacilityId);
		if (!own) {
			try {
				own = fromFacilityId.equals(access.resolveViewer(userId, usrMappingId).facilityId);
			} catch (IndentException e) {
				if (e.getStatusCode() != IndentException.FORBIDDEN) {
					throw e;
				}
			}
		}
		if (!own) {
			throw IndentException.forbidden("Store " + fromFacilityId + " is not one of your stores");
		}
		Object[] f = lookup.findFacility(fromFacilityId);
		if (f == null) {
			throw IndentException.badRequest("Store " + fromFacilityId + " is not active");
		}
		StoreContext ctx = new StoreContext();
		ctx.userId = userId;
		ctx.facilityId = fromFacilityId;
		ctx.providerServiceMapId = IndentLookupDao.toInt(f[4]);
		return ctx;
	}

	/**
	 * Service lines whose Item Master the indent pickers use: in the store's state, ALL service
	 * lines of inventory.indent.item-service-lines (default Inventory,HWC) that have items, plus
	 * the store's own m_facility.ProviderServiceMapID and the mapping's. Earlier only the first
	 * line with items was used, so medicines of the other lines (HWC, Stop TB ...) never showed.
	 * Empty = no filter (no store).
	 */
	private List<Integer> itemPsms(StoreContext ctx) {
		if (ctx.facilityId == null) {
			return ctx.providerServiceMapId == null ? List.of() : List.of(ctx.providerServiceMapId);
		}
		java.util.Set<Integer> out = new java.util.LinkedHashSet<>();
		Integer stateId = lookup.findFacilityStateId(ctx.facilityId);
		for (String line : access.getItemServiceLines()) {
			List<Integer> psms = lookup.findServiceLinePsms(stateId, line);
			if (!psms.isEmpty() && lookup.hasItems(psms)) {
				out.addAll(psms);
			}
		}
		Object[] fac = lookup.findFacility(ctx.facilityId);
		if (fac != null && fac[4] != null) {
			out.add(IndentLookupDao.toInt(fac[4]));
		}
		if (ctx.providerServiceMapId != null) {
			out.add(ctx.providerServiceMapId);
		}
		return new ArrayList<>(out);
	}

	private StoreContext lookupStore(Integer userId, Integer usrMappingId) {
		try {
			return access.resolveViewer(userId, usrMappingId);
		} catch (IndentException e) {
			if (e.getStatusCode() != IndentException.FORBIDDEN || usrMappingId != null) {
				throw e;
			}
			StoreContext ctx = new StoreContext();
			ctx.userId = userId;
			return ctx;
		}
	}

	/* ================================================================== */
	/* 6-9. Save / submit / delete / cancel */
	/* ================================================================== */

	@Override
	@Transactional
	public String save(Integer userId, IndentSaveRequest request) {
		if (request == null) {
			throw IndentException.badRequest("Request body is required");
		}
		// admin screens send the From / To store of /indent/adminHierarchy; others use their store mapping
		StoreContext store = request.getFromFacilityId() != null
				? access.resolveHierarchyStore(userId, request.getServiceID(), request.getFromFacilityId(),
						request.getToFacilityId(), request.getToUserID())
				: access.resolveStore(userId, request.getUsrMappingId());
		access.requireRequester(store, "raise an indent");
		requireParentStore(store);
		ValidLines valid = validateSave(request);
		String type = valid.type;
		String actor = String.valueOf(userId);

		Indent indent;
		boolean isNew = request.getIndentId() == null;
		if (isNew) {
			indent = new Indent();
			indent.setIndentNumber(generateIndentNumber(store));
			indent.setIndentDate(Date.valueOf(LocalDate.now()));
			indent.setFromFacilityId(store.facilityId);
			indent.setStatus(Indent.STATUS_DRAFT);
			indent.setCreatedBy(actor);
		} else {
			indent = loadIndent(request.getIndentId());
			if (!Objects.equals(indent.getFromFacilityId(), store.facilityId)) {
				throw IndentException.forbidden("This indent was not raised by your store");
			}
			if (!Indent.STATUS_DRAFT.equals(indent.getStatus())) {
				throw IndentException.badRequest("Only a Draft indent can be edited. Current status: "
						+ indent.getStatus());
			}
			indent.setModifiedBy(actor);
			for (IndentItem old : activeLines(indent.getIndentId())) {
				old.setDeleted(Boolean.TRUE);
				old.setModifiedBy(actor);
				indentItemRepo.save(old);
			}
		}
		indent.setIndentType(type);
		indent.setToFacilityId(store.parentFacilityId);
		indent.setToUserId(request.getToUserID());
		indent.setProviderServiceMapId(store.providerServiceMapId);
		indent.setStoreManagerId(store.storeManagerId);
		indent.setStoreManagerName(store.storeManagerName);
		indent.setRemarks(trimToNull(request.getRemarks()));
		indent = indentRepo.save(indent);
		if (isNew) {
			addHistory(indent.getIndentId(), null, null, Indent.STATUS_DRAFT, null, actor, store.facilityId);
		}

		boolean assets = Indent.TYPE_ASSETS.equals(type);
		List<IndentItem> saved = new ArrayList<>();
		for (int k = 0; k < valid.lines.size(); k++) {
			IndentSaveRequest.Line l = valid.lines.get(k);
			IndentItem li = new IndentItem();
			li.setIndentId(indent.getIndentId());
			li.setItemId(assets ? null : l.getItemId());
			li.setAssetCategoryId(assets ? l.getAssetCategoryId() : null);
			li.setAssetModel(assets ? trimToNull(l.getAssetModel()) : null);
			li.setRequestedQty(valid.qty.get(k));
			li.setRequiredByDate(valid.requiredBy.get(k));
			li.setRemarks(trimToNull(l.getRemarks()));
			li.setStatus(IndentItem.STATUS_PENDING);
			li.setFulfilledQty(0);
			li.setCreatedBy(actor);
			snapshotStock(store.facilityId, li);
			saved.add(indentItemRepo.save(li));
		}

		if (Boolean.TRUE.equals(request.getSubmit())) {
			return submitInternal(store, indent, saved, actor);
		}
		return views.toJson(views.enrichOne(indent, saved, View.REQUESTER), View.REQUESTER).toString();
	}

	@Override
	@Transactional
	public String submit(Integer userId, Integer usrMappingId, Integer indentId) {
		Indent indent = loadIndent(indentId);
		StoreContext store;
		try {
			store = access.resolveStore(userId, usrMappingId);
		} catch (IndentException e) {
			if (e.getStatusCode() != IndentException.FORBIDDEN) {
				throw e;
			}
			// admin without an Inventory store: the indent's own From / To store, checked against the hierarchy
			store = access.resolveHierarchyStore(userId, null, indent.getFromFacilityId(), indent.getToFacilityId(),
					indent.getToUserId());
		}
		access.requireRequester(store, "submit an indent");
		requireParentStore(store);
		if (!Objects.equals(indent.getFromFacilityId(), store.facilityId)) {
			throw IndentException.forbidden("This indent was not raised by your store");
		}
		if (!Indent.STATUS_DRAFT.equals(indent.getStatus())) {
			throw IndentException.badRequest("Only a Draft indent can be submitted. Current status: "
					+ indent.getStatus());
		}
		List<IndentItem> lines = activeLines(indent.getIndentId());
		if (lines.isEmpty()) {
			throw IndentException.validation(
					List.of(IndentFieldError.header("items", "Add at least one item before submitting")));
		}
		return submitInternal(store, indent, lines, String.valueOf(userId));
	}

	/**
	 * The one submit path used by /submit and by /save with submit = true:
	 * refresh To Store and store manager, re-capture stock and threshold, run
	 * the duplicate check, move to Submitted.
	 */
	private String submitInternal(StoreContext store, Indent indent, List<IndentItem> lines, String actor) {
		indent.setToFacilityId(store.parentFacilityId);
		indent.setStoreManagerId(store.storeManagerId);
		indent.setStoreManagerName(store.storeManagerName);
		boolean anyDuplicate = false;
		for (IndentItem li : lines) {
			snapshotStock(store.facilityId, li);
			List<IndentItem> open = li.getItemId() != null
					? indentItemRepo.findOpenLinesForItem(indent.getFromFacilityId(), li.getItemId(),
							indent.getIndentId(), OPEN_STATUSES)
					: indentItemRepo.findOpenLinesForAsset(indent.getFromFacilityId(), li.getAssetCategoryId(),
							indent.getIndentId(), OPEN_STATUSES);
			if (!open.isEmpty()) {
				li.setPossibleDuplicate(Boolean.TRUE);
				li.setDuplicateOfIndentId(open.get(0).getIndentId());
				anyDuplicate = true;
			} else {
				li.setPossibleDuplicate(Boolean.FALSE);
				li.setDuplicateOfIndentId(null);
			}
			li.setStatus(IndentItem.STATUS_PENDING);
			li.setModifiedBy(actor);
			indentItemRepo.save(li);
		}
		String from = indent.getStatus();
		indent.setPossibleDuplicate(anyDuplicate);
		indent.setStatus(Indent.STATUS_SUBMITTED);
		indent.setSubmittedBy(actor);
		indent.setSubmittedDate(new Timestamp(System.currentTimeMillis()));
		indent.setModifiedBy(actor);
		indentRepo.save(indent);
		addHistory(indent.getIndentId(), null, from, Indent.STATUS_SUBMITTED,
				anyDuplicate ? "Flagged as possible duplicate" : null, actor, store.facilityId);
		return views.toJson(views.enrichOne(indent, lines, View.REQUESTER), View.REQUESTER).toString();
	}

	@Override
	@Transactional
	public String deleteDraft(Integer userId, Integer usrMappingId, Integer indentId) {
		StoreContext store = access.resolveStore(userId, usrMappingId);
		access.requireRequester(store, "delete a draft indent");
		Indent indent = loadIndent(indentId);
		if (!Objects.equals(indent.getFromFacilityId(), store.facilityId)) {
			throw IndentException.forbidden("This indent was not raised by your store");
		}
		if (!Indent.STATUS_DRAFT.equals(indent.getStatus())) {
			throw IndentException.badRequest("Only a Draft indent can be deleted");
		}
		String actor = String.valueOf(userId);
		for (IndentItem li : activeLines(indentId)) {
			li.setDeleted(Boolean.TRUE);
			li.setModifiedBy(actor);
			indentItemRepo.save(li);
		}
		indent.setDeleted(Boolean.TRUE);
		indent.setModifiedBy(actor);
		indentRepo.save(indent);
		addHistory(indentId, null, Indent.STATUS_DRAFT, "Deleted", null, actor, store.facilityId);
		JsonObject o = new JsonObject();
		o.addProperty("indentId", indentId);
		o.addProperty("deleted", true);
		return o.toString();
	}

	@Override
	@Transactional
	public String cancel(Integer userId, IndentCancelRequest request) {
		if (request == null || request.getIndentId() == null) {
			throw IndentException.badRequest("indentId is required");
		}
		StoreContext store = access.resolveStore(userId, request.getUsrMappingId());
		access.requireRequester(store, "cancel an indent");
		String reason = trimToNull(request.getReason());
		if (reason == null) {
			throw IndentException.validation(List.of(IndentFieldError.header("reason", "Cancel reason is mandatory")));
		}
		Indent indent = loadIndent(request.getIndentId());
		if (!Objects.equals(indent.getFromFacilityId(), store.facilityId)) {
			throw IndentException.forbidden("This indent was not raised by your store");
		}
		if (!Indent.STATUS_SUBMITTED.equals(indent.getStatus())) {
			throw IndentException.badRequest("Only a Submitted indent can be cancelled. Current status: "
					+ indent.getStatus());
		}
		List<IndentItem> lines = activeLines(indent.getIndentId());
		if (lines.stream().anyMatch(l -> !IndentItem.STATUS_PENDING.equals(l.getStatus()))) {
			throw IndentException.badRequest("The level above has already acted on this indent, so it cannot be cancelled");
		}
		String actor = String.valueOf(userId);
		Timestamp now = new Timestamp(System.currentTimeMillis());
		for (IndentItem li : lines) {
			li.setStatus(IndentItem.STATUS_CANCELLED);
			li.setModifiedBy(actor);
			indentItemRepo.save(li);
		}
		indent.setStatus(Indent.STATUS_CANCELLED);
		indent.setCancelReason(reason);
		indent.setCancelledBy(actor);
		indent.setCancelledDate(now);
		indent.setModifiedBy(actor);
		indentRepo.save(indent);
		addHistory(indent.getIndentId(), null, Indent.STATUS_SUBMITTED, Indent.STATUS_CANCELLED, reason, actor,
				store.facilityId);
		return views.toJson(views.enrichOne(indent, lines, View.REQUESTER), View.REQUESTER).toString();
	}

	/* ================================================================== */
	/* 10-12. My Indents */
	/* ================================================================== */

	@Override
	@Transactional(readOnly = true)
	public String getRaised(Integer userId, IndentListFilter filter) {
		IndentListFilter f = filter == null ? new IndentListFilter() : filter;
		IndentRegisterDao.Criteria c = new IndentRegisterDao.Criteria();
		// every store the caller raises from: the mapping store and the admin hierarchy stores
		c.fromFacilityIn = new ArrayList<>(raisingStores(userId, f));
		c.includeOwnDrafts = true;
		c.draftsOfFromStores = true;
		c.indentType = normalizeIndentTypeOrNull(f.getIndentType());
		c.statuses = parseStatuses(f.getStatus(), ALL_STATUSES);
		c.dateFrom = parseDate(f.getFromDate(), "fromDate");
		c.dateTo = parseDate(f.getToDate(), "toDate");
		checkRange(c.dateFrom, c.dateTo);
		c.search = f.getSearch();
		return pagedRows(c, IndentRegisterDao.Sort.NEWEST, f, View.REQUESTER).toString();
	}

	/**
	 * Stores whose raised indents the caller sees: the store of the Inventory / Provider
	 * Admin mapping (requester roles) plus the caller's stores in the admin hierarchy, where
	 * admins raise indents from (POST /indent/save with fromFacilityId). fromFacilityId
	 * narrows it to one of them.
	 */
	private Set<Integer> raisingStores(Integer userId, IndentListFilter f) {
		Set<Integer> stores = new LinkedHashSet<>();
		IndentException mappingError = null;
		try {
			StoreContext store = access.resolveStore(userId, f.getUsrMappingId());
			access.requireRequester(store, "view raised indents");
			stores.add(store.facilityId);
		} catch (IndentException e) {
			if (e.getStatusCode() == IndentException.UNAUTHORIZED) {
				throw e;
			}
			mappingError = e;
		}
		stores.addAll(access.hierarchyStoreIds(userId, f.getServiceID()));
		if (f.getFromFacilityId() != null) {
			if (!stores.contains(f.getFromFacilityId())) {
				throw IndentException.forbidden("Store " + f.getFromFacilityId() + " is not one of your stores");
			}
			return new LinkedHashSet<>(List.of(f.getFromFacilityId()));
		}
		if (stores.isEmpty()) {
			throw mappingError != null ? mappingError
					: IndentException.forbidden("No store is mapped to the logged-in user");
		}
		return stores;
	}

	@Override
	@Transactional
	public String getById(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			Integer indentId) {
		Indent indent = loadIndent(indentId);
		View view = callerView(userId, usrMappingId, serviceId, fromFacilityId, indent);
		if (isFulfilmentTracked(indent.getStatus())) {
			recalcFulfilment(indent, "system");
		}
		return views.toJson(views.enrichOne(indent, activeLines(indentId), view), view).toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String getHistory(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			Integer indentId) {
		Indent indent = loadIndent(indentId);
		callerView(userId, usrMappingId, serviceId, fromFacilityId, indent);
		List<IndentStatusHistory> rows = historyRepo.findByIndentIdOrderByHistoryIdAsc(indentId);

		Set<Integer> userIds = new HashSet<>();
		rows.forEach(h -> {
			Integer id = IndentViewBuilder.parseUserId(h.getCreatedBy());
			if (id != null) {
				userIds.add(id);
			}
		});
		Map<Integer, String> names = lookup.findUserFullNames(userIds);
		Set<Integer> storeIds = new HashSet<>();
		storeIds.add(indent.getFromFacilityId());
		storeIds.add(indent.getToFacilityId());
		rows.forEach(h -> {
			if (h.getActorFacilityId() != null) {
				storeIds.add(h.getActorFacilityId());
			}
		});
		storeIds.remove(null);
		Map<Integer, String> storeNames = lookup.findFacilityNames(storeIds);

		// line names, including lines later replaced in a Draft edit
		Map<Integer, String> lineNames = new HashMap<>();
		List<IndentItem> allLines = indentItemRepo.findByIndentId(indentId);
		Set<Integer> itemIds = new HashSet<>();
		Set<Integer> assetIds = new HashSet<>();
		allLines.forEach(l -> {
			if (l.getItemId() != null) {
				itemIds.add(l.getItemId());
			}
			if (l.getAssetCategoryId() != null) {
				assetIds.add(l.getAssetCategoryId());
			}
		});
		Map<Integer, Object[]> items = lookup.findItems(itemIds);
		Map<Integer, Object[]> assets = lookup.findAssetCategories(assetIds);
		for (IndentItem l : allLines) {
			String name = null;
			if (l.getItemId() != null && items.containsKey(l.getItemId())) {
				name = (String) items.get(l.getItemId())[1];
			} else if (l.getAssetCategoryId() != null && assets.containsKey(l.getAssetCategoryId())) {
				name = (String) assets.get(l.getAssetCategoryId())[2]
						+ (l.getAssetModel() == null ? "" : " - " + l.getAssetModel());
			}
			lineNames.put(l.getIndentItemId(), name);
		}

		for (IndentStatusHistory h : rows) {
			h.setCreatedByName(IndentViewBuilder.userName(names, h.getCreatedBy()));
			Integer actorStore = h.getActorFacilityId() != null ? h.getActorFacilityId()
					: guessActorStore(indent, h);
			h.setCreatedByStore(actorStore == null ? null : storeNames.get(actorStore));
			h.setIndentItemName(h.getIndentItemId() == null ? null : lineNames.get(h.getIndentItemId()));
		}
		return OutputMapper.gson().toJson(rows);
	}

	/** For rows written before ActorFacilityID existed. */
	private static Integer guessActorStore(Indent indent, IndentStatusHistory h) {
		if ("system".equals(h.getCreatedBy())) {
			return null;
		}
		String to = h.getToStatus();
		if (Indent.STATUS_DRAFT.equals(to) || Indent.STATUS_SUBMITTED.equals(to)
				|| Indent.STATUS_CANCELLED.equals(to) || "Deleted".equals(to)) {
			return indent.getFromFacilityId();
		}
		return indent.getToFacilityId();
	}

	/* ================================================================== */
	/* 13-16. Approve Indent screen */
	/* ================================================================== */

	@Override
	@Transactional(readOnly = true)
	public String getForApproval(Integer userId, IndentListFilter filter) {
		IndentListFilter f = filter == null ? new IndentListFilter() : filter;
		IndentRegisterDao.Criteria c = new IndentRegisterDao.Criteria();
		// Store Manager (Inventory mapping) and / or admin (indents raised to them or to their
		// adminHierarchy stores, narrowed by serviceID)
		if (f.getUsrMappingId() != null) {
			// T2: a store chosen on screen (Stock Transfer: Serviceline -> State) - only that store
			StoreContext store = access.resolveStore(userId, f.getUsrMappingId());
			c.approverStores = new ArrayList<>(List.of(store.facilityId));
		} else {
			c.approverStores = new ArrayList<>(approverStores(userId, null, f.getServiceID()));
			c.approverUserId = userId;
		}
		c.fromFacilityId = f.getFromFacilityId();
		c.indentType = normalizeIndentTypeOrNull(f.getIndentType());
		Collection<String> statuses = parseStatuses(f.getStatus(), NON_DRAFT_STATUSES);
		c.statuses = statuses == null ? AWAITING_ACTION : statuses;
		c.dateFrom = parseDate(f.getFromDate(), "fromDate");
		c.dateTo = parseDate(f.getToDate(), "toDate");
		checkRange(c.dateFrom, c.dateTo);
		c.search = f.getSearch();
		c.onlyDuplicates = Boolean.TRUE.equals(f.getOnlyDuplicates());
		c.alertCutoff = views.alertCutoff();
		if (Boolean.TRUE.equals(f.getOnlyAlerts())) {
			c.pendingSince = c.alertCutoff;
		}
		JsonObject page = pagedRows(c, IndentRegisterDao.Sort.APPROVAL, f, View.APPROVER);
		// T2: location of the requesting store, so Transfer can match the chosen destination
		JsonArray rows = page.getAsJsonArray("rows");
		if (rows != null && rows.size() > 0) {
			Set<Integer> from = new HashSet<>();
			rows.forEach(r -> {
				JsonElement id = r.getAsJsonObject().get("fromFacilityId");
				if (id != null && !id.isJsonNull()) {
					from.add(id.getAsInt());
				}
			});
			Map<Integer, Integer[]> loc = lookup.findFacilityLocationIds(from);
			rows.forEach(r -> {
				JsonObject o = r.getAsJsonObject();
				JsonElement id = o.get("fromFacilityId");
				Integer[] l = id == null || id.isJsonNull() ? null : loc.get(id.getAsInt());
				o.addProperty("fromStateID", l == null ? null : l[0]);
				o.addProperty("fromDistrictID", l == null ? null : l[1]);
				o.addProperty("fromBlockID", l == null ? null : l[2]);
			});
		}
		return page.toString();
	}

	@Override
	@Transactional
	public String takeAction(Integer userId, IndentActionRequest request) {
		if (request == null || request.getIndentId() == null) {
			throw IndentException.badRequest("indentId is required");
		}
		if (request.getItems() == null || request.getItems().isEmpty()) {
			throw IndentException.validation(List.of(IndentFieldError.header("items", "At least one line action is required")));
		}
		Indent indent = loadIndent(request.getIndentId());
		// Store Manager of the To store, or the admin the indent was raised to (ToUserID) /
		// whose adminHierarchy stores include the To store
		Set<Integer> mine = approverStores(userId, request.getUsrMappingId(), request.getServiceID());
		boolean toMe = Objects.equals(indent.getToUserId(), userId);
		if (!toMe && !mine.contains(indent.getToFacilityId())) {
			throw IndentException.forbidden("This indent was not raised to you or your store");
		}
		StoreContext store = new StoreContext();
		store.userId = userId;
		store.facilityId = indent.getToFacilityId();
		if (!AWAITING_ACTION.contains(indent.getStatus())) {
			throw IndentException.badRequest("Indent is " + indent.getStatus() + " and cannot be actioned");
		}
		String actor = String.valueOf(userId);
		Timestamp now = new Timestamp(System.currentTimeMillis());

		List<IndentItem> lines = activeLines(indent.getIndentId());
		Map<Integer, IndentItem> byId = new HashMap<>();
		lines.forEach(l -> byId.put(l.getIndentItemId(), l));

		// 1) validate every line, collecting errors
		List<IndentFieldError> errors = new ArrayList<>();
		Set<Integer> seen = new HashSet<>();
		Map<Integer, String> actions = new HashMap<>();
		for (IndentActionRequest.Line a : request.getItems()) {
			Integer id = a.getIndentItemId();
			if (id == null || !byId.containsKey(id)) {
				errors.add(IndentFieldError.indentLine(id, "indentItemId", "Line does not belong to this indent"));
				continue;
			}
			if (!seen.add(id)) {
				errors.add(IndentFieldError.indentLine(id, "indentItemId", "Line is repeated in the request"));
				continue;
			}
			IndentItem li = byId.get(id);
			if (!IndentItem.STATUS_PENDING.equals(li.getStatus()) && !IndentItem.STATUS_HOLD.equals(li.getStatus())) {
				errors.add(IndentFieldError.indentLine(id, "action", "Line is already " + li.getStatus()));
				continue;
			}
			String action;
			try {
				action = normalizeAction(a.getAction());
			} catch (IndentException e) {
				errors.add(IndentFieldError.indentLine(id, "action", e.getMessage()));
				continue;
			}
			String reason = trimToNull(a.getReason());
			if (IndentItem.ACTION_REJECT.equals(action) && reason == null) {
				errors.add(IndentFieldError.indentLine(id, "reason", "Reject reason is mandatory"));
			} else if (IndentItem.ACTION_HOLD.equals(action) && reason == null) {
				errors.add(IndentFieldError.indentLine(id, "reason", "Hold reason is mandatory"));
			} else if (IndentItem.ACTION_APPROVE.equals(action)) {
				Integer qty = a.getApprovedQty();
				if (qty == null) {
					errors.add(IndentFieldError.indentLine(id, "approvedQty", "Approved qty is required"));
				} else if (qty < 0 || qty > li.getRequestedQty()) {
					errors.add(IndentFieldError.indentLine(id, "approvedQty",
							"Approved qty must be between 0 and " + li.getRequestedQty()));
				} else if (qty == 0 && reason == null) {
					errors.add(IndentFieldError.indentLine(id, "reason",
							"Rejection reason is mandatory when approved qty is 0"));
				}
			}
			actions.put(id, action);
		}
		if (!errors.isEmpty()) {
			throw IndentException.validation(errors);
		}

		// 2) apply
		List<JsonObject> warnings = new ArrayList<>();
		for (IndentActionRequest.Line a : request.getItems()) {
			IndentItem li = byId.get(a.getIndentItemId());
			String action = actions.get(li.getIndentItemId());
			String reason = trimToNull(a.getReason());
			String from = li.getStatus();
			if (IndentItem.ACTION_REJECT.equals(action)) {
				li.setApprovedQty(0);
				li.setStatus(IndentItem.STATUS_REJECTED);
			} else if (IndentItem.ACTION_HOLD.equals(action)) {
				li.setApprovedQty(null);
				li.setStatus(IndentItem.STATUS_HOLD);
			} else {
				int qty = a.getApprovedQty();
				if (qty == 0) {
					action = IndentItem.ACTION_REJECT;
					li.setStatus(IndentItem.STATUS_REJECTED);
				} else {
					li.setStatus(qty == li.getRequestedQty() ? IndentItem.STATUS_APPROVED
							: IndentItem.STATUS_PARTIALLY_APPROVED);
					int available = store.facilityId == null ? 0 : views.supplierStock(store.facilityId, li);
					if (store.facilityId != null && qty > available) {
						JsonObject w = new JsonObject();
						w.addProperty("indentItemId", li.getIndentItemId());
						w.addProperty("message", "Approved qty " + qty + " is more than your available stock " + available);
						warnings.add(w);
					}
				}
				li.setApprovedQty(qty);
			}
			li.setAction(action);
			li.setActionReason(reason);
			li.setActionedBy(actor);
			li.setActionedDate(now);
			li.setModifiedBy(actor);
			indentItemRepo.save(li);
			addHistory(indent.getIndentId(), li.getIndentItemId(), from, li.getStatus(), reason, actor,
					store.facilityId);
		}

		String fromHeader = indent.getStatus();
		String toHeader = deriveHeaderStatus(lines);
		indent.setStatus(toHeader);
		indent.setActionedBy(actor);
		indent.setActionedDate(now);
		indent.setModifiedBy(actor);
		indentRepo.save(indent);
		if (!Objects.equals(fromHeader, toHeader)) {
			addHistory(indent.getIndentId(), null, fromHeader, toHeader, null, actor, store.facilityId);
		}

		JsonObject out = new JsonObject();
		out.add("indent", views.toJson(views.enrichOne(indent, lines, View.APPROVER), View.APPROVER));
		out.add("warnings", IndentViewBuilder.array(warnings));
		return out.toString();
	}

	@Override
	@Transactional
	public String getPendingAlerts(Integer userId, Integer usrMappingId) {
		StoreContext store = access.resolveStore(userId, usrMappingId);
		access.requireApprover(store, "view pending alerts");
		List<Indent> list = indentRepo.findPendingBefore(store.facilityId, AWAITING_ACTION, views.alertCutoff());
		for (Indent i : list) {
			if (!Boolean.TRUE.equals(i.getPendingAlertRaised())) {
				i.setPendingAlertRaised(Boolean.TRUE);
				indentRepo.save(i);
				logger.info("Indent {} pending with store {} for more than {} days", i.getIndentNumber(),
						store.facilityId, views.getPendingAlertDays());
			}
		}
		views.enrichWithLines(list, View.APPROVER);
		JsonArray arr = new JsonArray();
		list.forEach(i -> arr.add(views.toJson(i, View.APPROVER)));
		return arr.toString();
	}

	@Override
	@Transactional(readOnly = true)
	public String getAlertCount(Integer userId, Integer usrMappingId) {
		StoreContext store = access.resolveStore(userId, usrMappingId);
		access.requireApprover(store, "view indent alerts");
		JsonObject o = new JsonObject();
		o.addProperty("pendingForApproval", listDao.countToStore(store.facilityId, Indent.STATUS_SUBMITTED));
		o.addProperty("pendingAlerts", listDao.countAlertsToStore(store.facilityId, views.alertCutoff()));
		o.addProperty("onHold", listDao.countToStore(store.facilityId, Indent.STATUS_HOLD));
		o.addProperty("readyToTransfer", listDao.countReadyToTransfer(store.facilityId));
		return o.toString();
	}

	/* ================================================================== */
	/* 17-19. Stock Transfer link */
	/* ================================================================== */

	@Override
	@Transactional
	public String getForTransfer(Integer userId, Integer usrMappingId, Integer receivingFacilityId) {
		StoreContext store = access.resolveStore(userId, usrMappingId);
		access.requireApprover(store, "transfer against an indent");
		List<Indent> out = new ArrayList<>();
		for (Indent i : indentRepo.findByToFacilityIdAndStatusInAndDeletedFalseOrderByIndentIdDesc(store.facilityId,
				TRANSFERABLE)) {
			if (receivingFacilityId != null && !receivingFacilityId.equals(i.getFromFacilityId())) {
				continue;
			}
			recalcFulfilment(i, "system"); // may move it to Fulfilled
			if (TRANSFERABLE.contains(i.getStatus())) {
				out.add(i);
			}
		}
		views.enrichWithLines(out, View.VIEWER);
		JsonArray arr = new JsonArray();
		for (Indent i : out) {
			List<IndentItem> open = i.getItems().stream()
					.filter(li -> li.getPendingQty() != null && li.getPendingQty() > 0).collect(Collectors.toList());
			if (open.isEmpty()) {
				continue;
			}
			i.setItems(open);
			arr.add(views.toJson(i, View.VIEWER));
		}
		return arr.toString();
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void lockAndValidateTransfer(Integer userId, IndentTransferCheck check) {
		if (check == null || check.getAgainstIndentId() == null) {
			return; // a transfer without an indent is allowed
		}
		// SELECT ... FOR UPDATE: a second transfer against this indent waits here until
		// the first one commits, then sees its quantities in the locking-read sums below.
		Indent indent = indentRepo.lockById(check.getAgainstIndentId());
		if (indent == null) {
			throw IndentException.validation(List.of(IndentFieldError.header("againstIndentId",
					"Indent " + check.getAgainstIndentId() + " not found")));
		}
		StoreContext store = access.resolveStore(userId, check.getUsrMappingId());
		access.requireApprover(store, "transfer against an indent");

		List<IndentFieldError> header = new ArrayList<>();
		if (!Objects.equals(store.facilityId, indent.getToFacilityId())
				|| (check.getFromFacilityId() != null && !check.getFromFacilityId().equals(indent.getToFacilityId()))) {
			header.add(IndentFieldError.header("fromFacilityId", "This indent was not raised to your store"));
		}
		if (check.getToFacilityId() != null && !check.getToFacilityId().equals(indent.getFromFacilityId())) {
			header.add(IndentFieldError.header("toFacilityId", "Transfer To must be the store that raised the indent"));
		}
		recalcFulfilment(indent, "system");
		if (!TRANSFERABLE.contains(indent.getStatus())) {
			header.add(IndentFieldError.header("againstIndentId",
					"Indent " + indent.getIndentNumber() + " is not approved (status: " + indent.getStatus() + ")"));
		}
		if (check.getLines() == null || check.getLines().isEmpty()) {
			header.add(IndentFieldError.header("lines", "Transfer has no lines"));
		}
		if (!header.isEmpty()) {
			throw IndentException.validation(header);
		}

		boolean assets = Indent.TYPE_ASSETS.equals(indent.getIndentType());
		List<IndentItem> indentLines = activeLines(indent.getIndentId());
		views.enrichOne(indent, indentLines, View.VIEWER); // names for messages
		Map<Integer, IndentItem> byLineId = new HashMap<>();
		Map<Integer, IndentItem> byKey = new HashMap<>();
		for (IndentItem li : indentLines) {
			byLineId.put(li.getIndentItemId(), li);
			if (li.getApprovedQty() != null && li.getApprovedQty() > 0) {
				byKey.put(assets ? li.getAssetCategoryId() : li.getItemId(), li);
			}
		}
		Map<Integer, Integer> unitCategory = new HashMap<>();
		if (assets) {
			List<Integer> unitIds = check.getLines().stream().map(IndentTransferCheck.Line::getAssetId)
					.filter(Objects::nonNull).collect(Collectors.toList());
			unitCategory = lookup.findAssetUnitCategories(unitIds);
		}

		List<IndentFieldError> errors = new ArrayList<>();
		Map<Integer, Integer> sentPerLine = new LinkedHashMap<>();
		Map<Integer, Integer> firstIndex = new HashMap<>();
		for (int k = 0; k < check.getLines().size(); k++) {
			IndentTransferCheck.Line l = check.getLines().get(k);
			int idx = l.getLineIndex() == null ? k : l.getLineIndex();
			Integer key;
			if (assets) {
				if (l.getAssetId() == null) {
					errors.add(IndentFieldError.line(idx, null, null, "assetId", "Asset is mandatory on an Assets indent"));
					continue;
				}
				key = unitCategory.get(l.getAssetId());
				if (key == null) {
					errors.add(IndentFieldError.line(idx, null, null, "assetId", "Asset " + l.getAssetId() + " not found"));
					continue;
				}
			} else {
				key = l.getItemId();
				if (key == null) {
					errors.add(IndentFieldError.line(idx, null, null, "itemId", "Item is mandatory"));
					continue;
				}
			}
			IndentItem target = l.getIndentItemId() != null ? byLineId.get(l.getIndentItemId()) : byKey.get(key);
			Integer keyOfTarget = target == null ? null : assets ? target.getAssetCategoryId() : target.getItemId();
			if (target == null || !key.equals(keyOfTarget) || target.getApprovedQty() == null
					|| target.getApprovedQty() <= 0) {
				errors.add(IndentFieldError.line(idx, assets ? null : key, assets ? key : null,
						l.getIndentItemId() != null ? "indentItemId" : assets ? "assetId" : "itemId",
						label(assets, key, target) + " is not on this indent"));
				continue;
			}
			int qty = l.getTransferredQuantity() == null ? (assets ? 1 : 0) : l.getTransferredQuantity();
			if (qty <= 0) {
				errors.add(IndentFieldError.line(idx, assets ? null : key, assets ? key : null, "transferredQuantity",
						"Transfer qty must be more than 0"));
				continue;
			}
			sentPerLine.merge(target.getIndentItemId(), qty, Integer::sum);
			firstIndex.putIfAbsent(target.getIndentItemId(), idx);
		}
		for (Map.Entry<Integer, Integer> e : sentPerLine.entrySet()) {
			IndentItem li = byLineId.get(e.getKey());
			int pending = Math.max(li.getApprovedQty() - (li.getFulfilledQty() == null ? 0 : li.getFulfilledQty()), 0);
			if (e.getValue() > pending) {
				Integer key = assets ? li.getAssetCategoryId() : li.getItemId();
				IndentFieldError err = IndentFieldError.line(firstIndex.get(e.getKey()), assets ? null : key,
						assets ? key : null, "transferredQuantity",
						label(assets, key, li) + ": only " + pending + " left to send on this indent");
				err.setIndentItemId(li.getIndentItemId());
				errors.add(err);
			}
		}
		if (!errors.isEmpty()) {
			throw IndentException.validation(errors);
		}
	}

	private static String label(boolean assets, Integer key, IndentItem li) {
		if (li != null) {
			if (!assets && li.getItemName() != null) {
				return "Item " + li.getItemName();
			}
			if (assets && li.getAssetName() != null) {
				return "Asset " + li.getAssetName();
			}
		}
		return (assets ? "Asset category " : "Item ") + key;
	}

	@Override
	@Transactional
	public String refreshFulfilment(Integer indentId) {
		Indent indent = lockedIndent(indentId);
		if (isFulfilmentTracked(indent.getStatus())) {
			recalcFulfilment(indent, "system");
		}
		return views.toJson(views.enrichOne(indent, activeLines(indentId), View.APPROVER), View.APPROVER).toString();
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public String refreshFulfilmentInTransaction(Integer indentId, String actor) {
		Indent indent = lockedIndent(indentId);
		if (isFulfilmentTracked(indent.getStatus())) {
			recalcFulfilment(indent, actor == null ? "system" : actor);
		}
		return indent.getStatus();
	}

	private Indent lockedIndent(Integer indentId) {
		if (indentId == null) {
			throw IndentException.badRequest("indentId is required");
		}
		Indent indent = indentRepo.lockById(indentId);
		if (indent == null) {
			throw IndentException.notFound("Indent " + indentId + " not found");
		}
		return indent;
	}

	private boolean isFulfilmentTracked(String status) {
		return Indent.STATUS_APPROVED.equals(status) || Indent.STATUS_PARTIALLY_APPROVED.equals(status)
				|| Indent.STATUS_FULFILLED.equals(status);
	}

	private void recalcFulfilment(Indent indent, String actor) {
		List<IndentItem> lines = activeLines(indent.getIndentId());
		boolean assets = Indent.TYPE_ASSETS.equals(indent.getIndentType());
		Map<Integer, Integer> perLine = new HashMap<>();
		Map<Integer, Integer> perKey = new HashMap<>();
		for (Object[] r : lookup.sumTransferred(indent.getIndentId())) {
			Integer lineId = IndentLookupDao.toInt(r[0]);
			Integer key = assets ? IndentLookupDao.toInt(r[2]) : IndentLookupDao.toInt(r[1]);
			int qty = IndentLookupDao.toIntOrZero(r[3]);
			if (lineId != null) {
				perLine.merge(lineId, qty, Integer::sum);
			} else if (key != null) {
				perKey.merge(key, qty, Integer::sum);
			}
		}

		boolean allDone = true;
		boolean anyApproved = false;
		for (IndentItem li : lines) {
			int approved = li.getApprovedQty() == null ? 0 : li.getApprovedQty();
			if (approved <= 0) {
				continue; // rejected lines do not block fulfilment
			}
			anyApproved = true;
			Integer key = li.getItemId() != null ? li.getItemId() : li.getAssetCategoryId();
			int qty = perLine.getOrDefault(li.getIndentItemId(), 0) + perKey.getOrDefault(key, 0);
			String before = li.getStatus();
			li.setFulfilledQty(qty);
			if (qty >= approved) {
				li.setStatus(IndentItem.STATUS_FULFILLED);
			} else {
				li.setStatus(approved == li.getRequestedQty() ? IndentItem.STATUS_APPROVED
						: IndentItem.STATUS_PARTIALLY_APPROVED);
				allDone = false;
			}
			indentItemRepo.save(li);
			if (!Objects.equals(before, li.getStatus())) {
				addHistory(indent.getIndentId(), li.getIndentItemId(), before, li.getStatus(),
						"Transferred " + qty + " of " + approved, actor, null);
			}
		}

		String before = indent.getStatus();
		String after;
		if (anyApproved && allDone) {
			after = Indent.STATUS_FULFILLED;
			if (indent.getFulfilledDate() == null) {
				indent.setFulfilledDate(new Timestamp(System.currentTimeMillis()));
			}
		} else {
			after = deriveHeaderStatus(lines);
			indent.setFulfilledDate(null);
		}
		if (!Objects.equals(before, after)) {
			indent.setStatus(after);
			indent.setModifiedBy(actor);
			addHistory(indent.getIndentId(), null, before, after, null, actor, null);
		}
		indentRepo.save(indent);
	}

	/**
	 * Header status from line statuses: any Pending -> Submitted; else any Hold ->
	 * Hold; else all Rejected -> Rejected; else every line Approved (or Fulfilled)
	 * for the full requested quantity -> Approved; otherwise Partially Approved.
	 */
	static String deriveHeaderStatus(List<IndentItem> lines) {
		boolean anyPending = false, anyHold = false, allRejected = true, allFull = true;
		for (IndentItem li : lines) {
			String s = li.getStatus();
			if (IndentItem.STATUS_PENDING.equals(s)) {
				anyPending = true;
			}
			if (IndentItem.STATUS_HOLD.equals(s)) {
				anyHold = true;
			}
			if (!IndentItem.STATUS_REJECTED.equals(s)) {
				allRejected = false;
			}
			int approved = li.getApprovedQty() == null ? 0 : li.getApprovedQty();
			if (IndentItem.STATUS_REJECTED.equals(s) || approved < li.getRequestedQty()) {
				allFull = false;
			}
		}
		if (anyPending) {
			return Indent.STATUS_SUBMITTED;
		}
		if (anyHold) {
			return Indent.STATUS_HOLD;
		}
		if (allRejected) {
			return Indent.STATUS_REJECTED;
		}
		return allFull ? Indent.STATUS_APPROVED : Indent.STATUS_PARTIALLY_APPROVED;
	}

	/* ================================================================== */
	/* Helpers */
	/* ================================================================== */

	/**
	 * Who sees what for one indent: requester role at the requesting store ->
	 * REQUESTER; Store Manager at the supplying store -> APPROVER; anyone whose
	 * register scope covers either store -> VIEWER (read only). Drafts: requesting
	 * store only.
	 */
	/**
	 * View for GET /indent/{id} and /history. First the Inventory mapping (viewFor);
	 * if that refuses, the admin-hierarchy stores, as on /indent/raised:
	 * indent raised from one of them -> REQUESTER (Drafts too); indent addressed to
	 * the caller (toUserId) or to one of their stores -> VIEWER (read only, not Drafts).
	 * serviceId narrows the hierarchy; fromFacilityId, when sent, must be one of its stores.
	 */
	private View callerView(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			Indent indent) {
		IndentException denied;
		try {
			StoreContext store = access.resolveViewer(userId, usrMappingId);
			try {
				return viewFor(store, indent);
			} catch (IndentException e) {
				if (e.getStatusCode() != IndentException.FORBIDDEN) {
					throw e;
				}
				denied = e;
			}
		} catch (IndentException e) {
			if (e.getStatusCode() != IndentException.FORBIDDEN) {
				throw e;
			}
			denied = IndentException.forbidden("This indent is outside your store's level");
		}
		Set<Integer> stores = access.hierarchyStoreIds(userId, serviceId);
		if (fromFacilityId != null) {
			stores.retainAll(Set.of(fromFacilityId));
		}
		if (stores.contains(indent.getFromFacilityId())) {
			return View.REQUESTER;
		}
		// the admin the indent was raised to (ToUserID) or who holds the To store: approver view
		boolean toSide = Objects.equals(indent.getToUserId(), userId) || stores.contains(indent.getToFacilityId());
		if (toSide && !Indent.STATUS_DRAFT.equals(indent.getStatus())) {
			return View.APPROVER;
		}
		// register view: an indent of a store under the admin's hierarchy stores (read only)
		if (!Indent.STATUS_DRAFT.equals(indent.getStatus())) {
			Set<Integer> scope = access.hierarchyScope(userId, serviceId, fromFacilityId);
			if (scope.contains(indent.getFromFacilityId()) || scope.contains(indent.getToFacilityId())) {
				return View.VIEWER;
			}
		}
		throw denied;
	}

	/**
	 * Stores whose incoming indents the caller may approve: their Inventory mapping store when
	 * the role is an approver, plus their adminHierarchy stores (narrowed by serviceId).
	 * Indents raised to the caller by ToUserID are handled by the callers.
	 */
	private Set<Integer> approverStores(Integer userId, Integer usrMappingId, Integer serviceId) {
		Set<Integer> out = new LinkedHashSet<>();
		try {
			StoreContext store = access.resolveStore(userId, usrMappingId);
			if (store.approver && store.facilityId != null) {
				out.add(store.facilityId);
			}
		} catch (IndentException e) {
			if (e.getStatusCode() != IndentException.FORBIDDEN) {
				throw e;
			}
		}
		out.addAll(access.hierarchyStoreIds(userId, serviceId));
		return out;
	}

	private View viewFor(StoreContext store, Indent indent) {
		boolean atFrom = store.facilityId != null && Objects.equals(indent.getFromFacilityId(), store.facilityId);
		boolean atTo = store.facilityId != null && Objects.equals(indent.getToFacilityId(), store.facilityId);
		if (Indent.STATUS_DRAFT.equals(indent.getStatus()) && !atFrom) {
			throw IndentException.forbidden("This indent has not been submitted yet");
		}
		if (atTo && store.approver) {
			return View.APPROVER;
		}
		if (atFrom && store.requester) {
			return View.REQUESTER;
		}
		List<Integer> scope = access.registerScope(store);
		if (scope == null || scope.contains(indent.getFromFacilityId()) || scope.contains(indent.getToFacilityId())) {
			return atFrom ? View.REQUESTER : View.VIEWER;
		}
		throw IndentException.forbidden("This indent is outside your store's level");
	}

	/** Shared by raised / forApproval: header rows with line totals, paginated. */
	private JsonObject pagedRows(IndentRegisterDao.Criteria c, IndentRegisterDao.Sort sort, IndentListFilter f,
			View view) {
		int pageNo = f.getPageNo() == null || f.getPageNo() < 1 ? 1 : f.getPageNo();
		int pageSize = f.getPageSize() == null || f.getPageSize() < 1 ? DEFAULT_PAGE_SIZE
				: Math.min(f.getPageSize(), MAX_PAGE_SIZE);
		long total = listDao.count(c);
		List<Indent> indents = total == 0 ? new ArrayList<>()
				: listDao.find(c, sort, (pageNo - 1) * pageSize, pageSize);
		views.enrichHeaders(indents);
		Map<Integer, long[]> totals = listDao
				.lineTotals(indents.stream().map(Indent::getIndentId).collect(Collectors.toList()));
		JsonArray rows = new JsonArray();
		for (Indent i : indents) {
			rows.add(views.toRow(i, totals.get(i.getIndentId()), view));
		}
		return IndentViewBuilder.page(total, pageNo, pageSize, rows);
	}

	private Object[] requireParentStore(StoreContext store) {
		Object[] parent = lookup.findFacility(store.parentFacilityId);
		if (parent == null) {
			throw IndentException.badRequest("The supplying store above " + store.facilityName + " (FacilityID "
					+ store.parentFacilityId + ") does not exist or is deleted");
		}
		return parent;
	}

	private Indent loadIndent(Integer indentId) {
		if (indentId == null) {
			throw IndentException.badRequest("indentId is required");
		}
		Indent indent = indentRepo.findByIndentIdAndDeletedFalse(indentId);
		if (indent == null) {
			throw IndentException.notFound("Indent " + indentId + " not found");
		}
		return indent;
	}

	private List<IndentItem> activeLines(Integer indentId) {
		return indentItemRepo.findByIndentIdAndDeletedFalseOrderByIndentItemIdAsc(indentId);
	}

	private void snapshotStock(Integer facilityId, IndentItem li) {
		if (li.getItemId() != null) {
			int stock = lookup.getItemStock(facilityId, li.getItemId());
			Integer threshold = lookup.getItemThreshold(facilityId, li.getItemId());
			li.setCurrentStock(stock);
			li.setThresholdLevel(threshold);
			li.setBelowThreshold(threshold != null && stock < threshold);
		} else {
			li.setCurrentStock(lookup.getAssetStock(facilityId, li.getAssetCategoryId(), li.getAssetModel()));
			li.setThresholdLevel(null); // threshold applies to Consumables / Medicines only
			li.setBelowThreshold(Boolean.FALSE);
		}
	}

	/** Validated save request: lines plus parsed qty / date per line. */
	private static class ValidLines {
		String type;
		List<IndentSaveRequest.Line> lines;
		List<Integer> qty = new ArrayList<>();
		List<Date> requiredBy = new ArrayList<>();
	}

	/** Collects every header and line problem, then throws once with fieldErrors. */
	private ValidLines validateSave(IndentSaveRequest request) {
		List<IndentFieldError> errors = new ArrayList<>();
		ValidLines v = new ValidLines();
		try {
			v.type = normalizeIndentType(request.getIndentType());
		} catch (IndentException e) {
			errors.add(IndentFieldError.header("indentType", e.getMessage()));
		}
		List<IndentSaveRequest.Line> lines = request.getItems();
		if (lines == null || lines.isEmpty()) {
			errors.add(IndentFieldError.header("items", "At least one item is required"));
			throw IndentException.validation(errors);
		}
		if (lines.size() > MAX_LINES) {
			errors.add(IndentFieldError.header("items", "An indent can have at most " + MAX_LINES + " lines"));
			throw IndentException.validation(errors);
		}
		if (Indent.TYPE_ASSETS.equals(v.type) && !assetsEnabled) {
			errors.add(IndentFieldError.header("indentType",
					"Asset indents are not available yet because asset transfers are not supported"));
			v.type = null;
		}
		if (v.type == null) {
			throw IndentException.validation(errors);
		}
		boolean assets = Indent.TYPE_ASSETS.equals(v.type);
		v.lines = lines;
		Set<Integer> keys = new HashSet<>();
		Map<Integer, Integer> keyIndex = new HashMap<>();
		for (int k = 0; k < lines.size(); k++) {
			IndentSaveRequest.Line l = lines.get(k);
			v.qty.add(null);
			v.requiredBy.add(null);
			if (l == null) {
				errors.add(IndentFieldError.line(k, null, null, "line", "Line is empty"));
				continue;
			}
			Integer itemId = assets ? null : l.getItemId();
			Integer assetId = assets ? l.getAssetCategoryId() : null;
			Integer key = assets ? assetId : itemId;
			if (key == null) {
				errors.add(IndentFieldError.line(k, itemId, assetId, assets ? "assetCategoryId" : "itemId",
						assets ? "Asset is mandatory" : "Item is mandatory"));
			} else if (!keys.add(key)) {
				errors.add(IndentFieldError.line(k, itemId, assetId, assets ? "assetCategoryId" : "itemId",
						(assets ? "This asset" : "This item") + " is already added on line " + (keyIndex.get(key) + 1)));
			} else {
				keyIndex.put(key, k);
			}
			BigDecimal q = l.getRequestedQty();
			if (q == null || q.signum() <= 0) {
				errors.add(IndentFieldError.line(k, itemId, assetId, "requestedQty", "Requested qty must be more than 0"));
			} else if (q.stripTrailingZeros().scale() > 0) {
				errors.add(IndentFieldError.line(k, itemId, assetId, "requestedQty", "Requested qty must be a whole number"));
			} else if (q.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
				errors.add(IndentFieldError.line(k, itemId, assetId, "requestedQty", "Requested qty is too large"));
			} else {
				v.qty.set(k, q.intValueExact());
			}
			String d = l.getRequiredByDate();
			if (d != null && !d.isBlank()) {
				try {
					LocalDate ld = LocalDate.parse(d.trim().length() > 10 ? d.trim().substring(0, 10) : d.trim());
					if (!ld.isAfter(LocalDate.now())) {
						errors.add(IndentFieldError.line(k, itemId, assetId, "requiredByDate",
								"Required by date must be a future date"));
					} else {
						v.requiredBy.set(k, Date.valueOf(ld));
					}
				} catch (DateTimeParseException e) {
					errors.add(IndentFieldError.line(k, itemId, assetId, "requiredByDate",
							"Required by date must be in yyyy-MM-dd format"));
				}
			}
		}
		// master checks
		if (assets) {
			Map<Integer, Object[]> cats = lookup.findAssetCategories(keyIndex.keySet());
			for (Map.Entry<Integer, Integer> e : keyIndex.entrySet()) {
				Object[] c = cats.get(e.getKey());
				if (c == null || Boolean.TRUE.equals(IndentLookupDao.toBool(c[4]))
						|| !"Active".equalsIgnoreCase((String) c[3])) {
					errors.add(IndentFieldError.line(e.getValue(), null, e.getKey(), "assetCategoryId",
							"Asset is not active"));
				}
			}
		} else {
			Map<Integer, Object[]> items = lookup.findItems(keyIndex.keySet());
			for (Map.Entry<Integer, Integer> e : keyIndex.entrySet()) {
				Object[] i = items.get(e.getKey());
				if (i == null || Boolean.TRUE.equals(IndentLookupDao.toBool(i[4]))) {
					errors.add(IndentFieldError.line(e.getValue(), e.getKey(), null, "itemId", "Item is not active"));
				}
			}
		}
		if (!errors.isEmpty()) {
			errors.sort(Comparator.comparing((IndentFieldError e) -> e.getLineIndex() == null ? -1 : e.getLineIndex()));
			throw IndentException.validation(errors);
		}
		return v;
	}

	private String generateIndentNumber(StoreContext store) {
		int year = LocalDate.now().getYear();
		long seq = lookup.nextIndentSequence(year);
		String code = store.facilityCode == null ? ""
				: store.facilityCode.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
		if (code.isEmpty()) {
			code = "S" + store.facilityId;
		}
		return String.format("IND/%s/%d/%06d", code, year, seq);
	}

	static Boolean parseItemClass(String itemClass) {
		if (itemClass == null || itemClass.isBlank()) {
			return null;
		}
		String c = itemClass.trim().toLowerCase(Locale.ROOT);
		if (c.startsWith("medicine")) {
			return Boolean.TRUE;
		}
		if (c.startsWith("consumable")) {
			return Boolean.FALSE;
		}
		throw IndentException.badRequest("itemClass must be Consumables or Medicines");
	}

	static String normalizeIndentType(String raw) {
		if (raw == null || raw.isBlank()) {
			throw IndentException.badRequest("Indent type is mandatory (CONSUMABLES_MEDICINES or ASSETS)");
		}
		String t = raw.trim().toUpperCase(Locale.ROOT);
		if (t.startsWith("ASSET")) {
			return Indent.TYPE_ASSETS;
		}
		if (t.startsWith("CONSUMABLE") || t.startsWith("MEDICINE")) {
			return Indent.TYPE_CONSUMABLES_MEDICINES;
		}
		throw IndentException.badRequest("Indent type must be CONSUMABLES_MEDICINES or ASSETS");
	}

	static String normalizeIndentTypeOrNull(String raw) {
		return raw == null || raw.isBlank() ? null : normalizeIndentType(raw);
	}

	static String normalizeAction(String raw) {
		if (raw == null || raw.isBlank()) {
			throw IndentException.badRequest("Action is mandatory (Approve, Reject or Hold)");
		}
		String a = raw.trim().toLowerCase(Locale.ROOT);
		if (a.startsWith("approve")) {
			return IndentItem.ACTION_APPROVE;
		}
		if (a.startsWith("reject")) {
			return IndentItem.ACTION_REJECT;
		}
		if (a.startsWith("hold")) {
			return IndentItem.ACTION_HOLD;
		}
		throw IndentException.badRequest("Action must be Approve, Reject or Hold");
	}

	static List<String> parseStatuses(String csv, List<String> allowed) {
		if (csv == null || csv.isBlank()) {
			return null;
		}
		List<String> out = new ArrayList<>();
		for (String s : csv.split(",")) {
			String v = s.trim();
			if (v.isEmpty()) {
				continue;
			}
			String match = allowed.stream().filter(x -> x.equalsIgnoreCase(v)).findFirst().orElse(null);
			if (match == null) {
				throw IndentException.badRequest("Unknown status '" + v + "'. Allowed: " + String.join(", ", allowed));
			}
			out.add(match);
		}
		return out.isEmpty() ? null : out;
	}

	static Date parseDate(String v, String name) {
		if (v == null || v.isBlank()) {
			return null;
		}
		try {
			return Date.valueOf(LocalDate.parse(v.trim().length() > 10 ? v.trim().substring(0, 10) : v.trim()));
		} catch (DateTimeParseException e) {
			throw IndentException.badRequest(name + " must be in yyyy-MM-dd format");
		}
	}

	static void checkRange(Date from, Date to) {
		if (from != null && to != null && from.after(to)) {
			throw IndentException.badRequest("fromDate cannot be after toDate");
		}
	}

	private static String trimToNull(String s) {
		return s == null || s.isBlank() ? null : s.trim();
	}

	private void addHistory(Integer indentId, Integer indentItemId, String from, String to, String reason,
			String actor, Integer actorFacilityId) {
		IndentStatusHistory h = new IndentStatusHistory();
		h.setIndentId(indentId);
		h.setIndentItemId(indentItemId);
		h.setFromStatus(from);
		h.setToStatus(to);
		h.setReason(reason);
		h.setCreatedBy(actor);
		h.setActorFacilityId(actorFacilityId);
		h.setCreatedDate(new Timestamp(System.currentTimeMillis()));
		historyRepo.save(h);
	}
}
