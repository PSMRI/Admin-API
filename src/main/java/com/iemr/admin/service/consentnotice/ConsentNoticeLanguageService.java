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
package com.iemr.admin.service.consentnotice;

import com.iemr.admin.data.consentnotice.ConsentNoticeLanguageRequest;
import com.iemr.admin.data.consentnotice.NoticeMessageView;

/**
 * Saves one language of the project's draft in one call (Consent-API spec 018, one button in Admin-UI): the text
 * (other than English) and the three recordings. All or nothing; throws {@link ConsentNoticeException} for a request
 * it refuses.
 */
public interface ConsentNoticeLanguageService {

	/** Saves the language's text and recordings; returns the saved message. */
	NoticeMessageView saveLanguage(ConsentNoticeLanguageRequest request);
}
