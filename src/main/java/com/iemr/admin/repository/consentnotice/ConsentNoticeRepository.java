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
package com.iemr.admin.repository.consentnotice;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.consentnotice.ConsentNotice;

import jakarta.persistence.LockModeType;

/** Consent notice versions ({@code db_identity.cm_notice}), read only. */
@Repository
public interface ConsentNoticeRepository extends JpaRepository<ConsentNotice, Long> {

	/** A project's newest version in one status for a context (a project has at most one draft). */
	Optional<ConsentNotice> findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(
			Integer projectId, String context, String status);

	/**
	 * Same as {@link #findFirstByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc}, locked until the
	 * transaction ends: a draft cannot be published (Consent-API A8) while a language is being saved into it.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ConsentNotice> findTopByProjectIdAndContextAndStatusAndDeletedFalseOrderByVersionNoDesc(
			Integer projectId, String context, String status);
}
