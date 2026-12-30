/*
* AMRIT – Accessible Medical Records via Integrated Technologies 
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
package com.iemr.admin.repository.consentpurpose;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.consentpurpose.ConsentPurposeServiceLine;

/** Service lines of the consent purposes ({@code db_identity.cm_purpose_serviceline}). */
@Repository
public interface ConsentPurposeServiceLineRepository extends JpaRepository<ConsentPurposeServiceLine, Long> {

	/** Every mapping of a code, removed ones included (so a re-added service line is restored, not duplicated). */
	List<ConsentPurposeServiceLine> findByPurposeCode(String purposeCode);

	/** The current mappings of the given codes. */
	List<ConsentPurposeServiceLine> findByPurposeCodeInAndDeletedFalse(Collection<String> purposeCodes);

	/** {@code [ServiceID, ServiceName]} of the given service lines that exist in the service master. */
	@Query(value = "SELECT ServiceID, ServiceName FROM m_ServiceMaster WHERE ServiceID IN (:ids) AND Deleted = 0",
			nativeQuery = true)
	List<Object[]> findServiceNames(@Param("ids") Collection<Integer> serviceIds);
}
