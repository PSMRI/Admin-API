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

import java.util.List;

import com.iemr.admin.data.consentnotice.ConsentLanguageView;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.NoticeMessageView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView;

/**
 * Consent messages per language for Admin-UI (Consent-API spec 018): the language master, what a project has per
 * language, one message, and saving a message in a language other than English into the project's draft. Every method
 * throws {@link ConsentNoticeException} for a request it refuses; nothing is then saved.
 */
public interface ConsentNoticeService {

	/** Every active consent language, English and Hindi (mandatory) first. */
	List<ConsentLanguageView> getLanguages();

	/** The project's draft and published versions for a context and, per active language, what each has. */
	NoticeMessagesView getMessages(ConsentNoticeRequest request);

	/** One message of the draft or the published version; only the identifying fields when there is none. */
	NoticeMessageView getMessage(ConsentNoticeRequest request);

	/** Adds or updates a message in a language other than English in the project's draft. */
	NoticeMessageView saveMessage(ConsentNoticeRequest request);
}
