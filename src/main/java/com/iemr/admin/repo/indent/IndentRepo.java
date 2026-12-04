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

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.indent.Indent;

import jakarta.persistence.LockModeType;

@Repository
public interface IndentRepo extends CrudRepository<Indent, Integer> {

	Indent findByIndentIdAndDeletedFalse(Integer indentId);

	/**
	 * SELECT … FOR UPDATE on the indent header. Every transfer / transfer cancel
	 * against the indent takes this lock first, so two transfers cannot both pass
	 * the pendingQty check. Must be called inside the caller's transaction.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT i FROM Indent i WHERE i.indentId = :id AND i.deleted = false")
	Indent lockById(@Param("id") Integer indentId);

	List<Indent> findByFromFacilityIdAndDeletedFalseOrderByIndentIdDesc(Integer fromFacilityId);

	List<Indent> findByFromFacilityIdAndStatusInAndDeletedFalseOrderByIndentIdDesc(Integer fromFacilityId,
			Collection<String> statuses);

	List<Indent> findByToFacilityIdAndStatusInAndDeletedFalseOrderByIndentIdDesc(Integer toFacilityId,
			Collection<String> statuses);

	@Query("SELECT i FROM Indent i WHERE i.toFacilityId = :toFacilityId AND i.deleted = false "
			+ "AND i.status IN :statuses AND i.submittedDate < :cutoff ORDER BY i.submittedDate ASC")
	List<Indent> findPendingBefore(@Param("toFacilityId") Integer toFacilityId,
			@Param("statuses") Collection<String> statuses, @Param("cutoff") Timestamp cutoff);
}
