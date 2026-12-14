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
package com.iemr.admin.repository.consentpurpose;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.consentpurpose.ConsentPurpose;

import jakarta.persistence.LockModeType;

/** Versions of the consent purposes in {@code db_identity.cm_purpose}. */
@Repository
public interface ConsentPurposeRepository extends JpaRepository<ConsentPurpose, Long> {

	/** The codes among {@code codes} that already exist, in any version, active or not. */
	@Query("select distinct p.purposeCode from ConsentPurpose p where p.purposeCode in :codes")
	List<String> findExistingCodes(@Param("codes") Collection<String> codes);

	/** The latest version of a code, locked until the transaction ends so two edits cannot both add a version. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ConsentPurpose> findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc(String purposeCode);

	/** The latest version of every code. */
	@Query("select p from ConsentPurpose p where p.deleted = false and p.version = (select max(q.version) "
			+ "from ConsentPurpose q where q.purposeCode = p.purposeCode and q.deleted = false)")
	List<ConsentPurpose> findLatestVersions();

	/** Switches off every active version of a code except {@code keepVersion}, and marks them for sync. */
	@Modifying(flushAutomatically = true)
	@Query("update ConsentPurpose p set p.active = false, p.modifiedBy = :modifiedBy, p.processed = 'N' "
			+ "where p.purposeCode = :code and p.version <> :keepVersion and p.active = true")
	int deactivateOtherVersions(@Param("code") String purposeCode, @Param("keepVersion") Integer keepVersion,
			@Param("modifiedBy") String modifiedBy);

	/** Codes of the PUBLISHED notices that list the purpose. */
	@Query(value = "SELECT DISTINCT n.NoticeCode FROM db_identity.cm_notice_purpose np "
			+ "JOIN db_identity.cm_notice n ON n.NoticeVersionID = np.NoticeVersionID "
			+ "WHERE np.PurposeCode = :code AND np.Deleted = 0 AND n.Deleted = 0 AND n.Status = 'PUBLISHED' "
			+ "ORDER BY n.NoticeCode", nativeQuery = true)
	List<String> findPublishedNoticeCodes(@Param("code") String purposeCode);
}
