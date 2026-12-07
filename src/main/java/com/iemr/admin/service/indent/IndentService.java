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

import com.iemr.admin.model.indent.IndentActionRequest;
import com.iemr.admin.model.indent.IndentCancelRequest;
import com.iemr.admin.model.indent.IndentListFilter;
import com.iemr.admin.model.indent.IndentSaveRequest;
import com.iemr.admin.model.indent.IndentTransferCheck;

/**
 * Bottom-up indent workflow: a store raises an indent to the store directly
 * above it; that store approves / partially approves / rejects / holds each
 * line; transfers against the indent fulfil it.
 *
 * All String-returning methods return JSON ready for OutputResponse.setResponse().
 * Failures are thrown as {@link IndentException} (status code, message, fieldErrors).
 */
public interface IndentService {

	/* ---------- Raise Indent screen ---------- */

	/** 1. Auto fields and role flags for the Raise Indent screen. */
	String getFormDefaults(Integer userId, Integer usrMappingId);

	/** 0. Store switcher: every Inventory mapping of the user with its store, role and flags. */
	String getMyStores(Integer userId);

	/** 2. Category dropdown: Inventory service line, optionally one item class. */
	String getItemCategories(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			String itemClass);

	/** 3. Type of asset dropdown. */
	String getAssetTypes(Integer userId);

	/** 4. Item dropdown with current stock / threshold of the requesting store. */
	String searchItems(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId, String itemClass,
			Integer itemCategoryId, String search);

	/** 5. Asset dropdown with models and current stock. */
	String searchAssets(Integer userId, Integer usrMappingId, String assetType, String search);

	/** 6. Create or update a Draft; submit = true runs exactly the submit steps. */
	String save(Integer userId, IndentSaveRequest request);

	/** 7. Submit a Draft. */
	String submit(Integer userId, Integer usrMappingId, Integer indentId);

	/** 8. Delete a Draft (soft delete). */
	String deleteDraft(Integer userId, Integer usrMappingId, Integer indentId);

	/* ---------- My Indents screen ---------- */

	/** 9. Requester withdraws a Submitted indent whose lines are all still Pending. */
	String cancel(Integer userId, IndentCancelRequest request);

	/** 10. Paginated indents raised by my store (headers only). */
	String getRaised(Integer userId, IndentListFilter filter);

	/** 11. One indent with lines (view depends on the caller). */
	String getById(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId, Integer indentId);

	/** 12. Status timeline, oldest first. */
	String getHistory(Integer userId, Integer usrMappingId, Integer serviceId, Integer fromFacilityId,
			Integer indentId);

	/* ---------- Approve Indent screen ---------- */

	/** 13. Paginated indents raised to my store (headers only), alerts first then oldest. */
	String getForApproval(Integer userId, IndentListFilter filter);

	/** 14. Approve / Reject / Hold lines; returns { indent, warnings }. */
	String takeAction(Integer userId, IndentActionRequest request);

	/** 15. Indents pending with my store beyond the alert days. */
	String getPendingAlerts(Integer userId, Integer usrMappingId);

	/** 16. Menu badge counts. */
	String getAlertCount(Integer userId, Integer usrMappingId);

	/* ---------- Stock Transfer link ---------- */

	/** 17. Against Indent No. dropdown: indents raised to my store with pendingQty > 0. */
	String getForTransfer(Integer userId, Integer usrMappingId, Integer receivingFacilityId);

	/**
	 * 18. Called by InventoryMovementServiceImpl.save inside its transaction, before
	 * the TRANSFER is written: locks the indent row (SELECT … FOR UPDATE) and checks
	 * status, stores, role, item on the indent and quantity within pendingQty.
	 * Throws IndentException (400 with fieldErrors, or 403); the movement is then
	 * rolled back. Requires an active transaction.
	 */
	void lockAndValidateTransfer(Integer userId, IndentTransferCheck check);

	/**
	 * Recalculate fulfilment inside the caller's transaction (after a TRANSFER is
	 * saved or cancelled) and return the indent's new status. Requires an active
	 * transaction.
	 */
	String refreshFulfilmentInTransaction(Integer indentId, String actor);

	/** 19. Recalculate fulfilment from TRANSFER movements; returns the indent (approver view). */
	String refreshFulfilment(Integer indentId);
}
