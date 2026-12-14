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
package com.iemr.admin.service.consentpurpose;

import java.util.List;

import com.iemr.admin.data.consentpurpose.ConsentPurposeRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeView;

/**
 * Consent purpose administration (Consent-API spec 015): purposes are configured from Admin-UI instead of seed
 * scripts. Every method throws {@link ConsentPurposeException} for a request it refuses; nothing is then saved.
 */
public interface ConsentPurposeService {

	/** Adds new purposes, all or none, each as version 1, active, with its service lines. */
	List<ConsentPurposeView> savePurposes(List<ConsentPurposeRequest> purposes);

	/**
	 * Updates a purpose from the version the admin loaded: a changed field adds a new version (earlier versions
	 * switched off); the service lines are replaced.
	 */
	ConsentPurposeView updatePurpose(ConsentPurposeRequest purpose);

	/** The latest version of every purpose, optionally only those mapped to {@code serviceId}. */
	List<ConsentPurposeView> getPurposes(Integer serviceId);

	/** Activates or deactivates a purpose; an inactive purpose is no longer shown on any consent screen. */
	ConsentPurposeView setActive(String purposeCode, Boolean active, String modifiedBy);
}
