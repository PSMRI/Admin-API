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

import com.iemr.admin.data.consentnotice.ConsentNoticeAudioRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.NoticeAudioView;

/**
 * Recordings of the consent messages in the project's draft (Consent-API spec 018): the consent message, the patient
 * declaration and the guardian message, per language. Every method throws {@link ConsentNoticeException} for a
 * request it refuses; nothing is then saved.
 */
public interface ConsentNoticeAudioService {

	/** Stores a recording for a message of the draft, replacing the previous one. */
	NoticeAudioView uploadAudio(ConsentNoticeAudioRequest request);

	/** Removes a recording from a message of the draft (nothing to do when there is none). */
	NoticeAudioView deleteAudio(ConsentNoticeRequest request);
}
