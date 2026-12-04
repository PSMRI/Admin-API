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
package com.iemr.admin.repo.indent;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.indent.IndentItem;

@Repository
public interface IndentItemRepo extends CrudRepository<IndentItem, Integer> {

	List<IndentItem> findByIndentIdAndDeletedFalseOrderByIndentItemIdAsc(Integer indentId);

	List<IndentItem> findByIndentIdInAndDeletedFalse(Collection<Integer> indentIds);

	/** All lines, including ones replaced while editing a Draft (history names). */
	List<IndentItem> findByIndentId(Integer indentId);

	/**
	 * Open lines (indent not Draft / Rejected / Fulfilled, line not Rejected /
	 * Fulfilled) raised by the same store for the same item, excluding one indent.
	 */
	@Query("SELECT li FROM IndentItem li, Indent h WHERE li.indentId = h.indentId "
			+ "AND h.deleted = false AND li.deleted = false AND h.fromFacilityId = :fromFacilityId "
			+ "AND h.indentId <> :excludeIndentId AND li.itemId = :itemId "
			+ "AND h.status IN :openHeaderStatuses AND li.status NOT IN ('Rejected', 'Fulfilled')")
	List<IndentItem> findOpenLinesForItem(@Param("fromFacilityId") Integer fromFacilityId,
			@Param("itemId") Integer itemId, @Param("excludeIndentId") Integer excludeIndentId,
			@Param("openHeaderStatuses") Collection<String> openHeaderStatuses);

	@Query("SELECT li FROM IndentItem li, Indent h WHERE li.indentId = h.indentId "
			+ "AND h.deleted = false AND li.deleted = false AND h.fromFacilityId = :fromFacilityId "
			+ "AND h.indentId <> :excludeIndentId AND li.assetCategoryId = :assetCategoryId "
			+ "AND h.status IN :openHeaderStatuses AND li.status NOT IN ('Rejected', 'Fulfilled')")
	List<IndentItem> findOpenLinesForAsset(@Param("fromFacilityId") Integer fromFacilityId,
			@Param("assetCategoryId") Integer assetCategoryId, @Param("excludeIndentId") Integer excludeIndentId,
			@Param("openHeaderStatuses") Collection<String> openHeaderStatuses);
}
