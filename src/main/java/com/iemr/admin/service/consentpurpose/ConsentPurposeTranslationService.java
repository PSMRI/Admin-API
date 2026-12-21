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

import com.iemr.admin.data.consentpurpose.ConsentPurpose;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationView;

/**
 * Purpose names and descriptions in the consent languages other than English (Consent-API spec 018), per purpose
 * version. Every method throws {@link ConsentPurposeException} for a request it refuses; nothing is then saved.
 */
public interface ConsentPurposeTranslationService {

	/** The translations of the latest version of a purpose. */
	List<ConsentPurposeTranslationView> getTranslations(String purposeCode);

	/** Adds or updates translations of the latest version of a purpose; returns all its translations. */
	List<ConsentPurposeTranslationView> saveTranslations(ConsentPurposeTranslationRequest request);

	/** Copies the translations of one purpose version to a new version (its name and description did not change). */
	void copyTranslations(Long fromPurposeId, ConsentPurpose to, String user);
}
