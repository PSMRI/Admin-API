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
package com.iemr.admin.data.consentnotice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

/** Unit tests for the consent message entities: sync flag on update, and the text kept out of {@code toString}. */
class ConsentNoticeEntitiesTest {

	@Test
	void anUpdatedMessageIsSyncedAgain() {
		ConsentNoticeTranslation t = new ConsentNoticeTranslation();
		t.setProcessed("P");

		t.markForSync();

		assertEquals("N", t.getProcessed());
	}

	@Test
	void theTextIsNotInToString() {
		ConsentNoticeTranslation t = new ConsentNoticeTranslation();
		t.setBody("secret body");
		ConsentNoticeRequest r = new ConsentNoticeRequest();
		r.setDeclaration("secret declaration");
		r.setCreatedBy("someone");

		assertFalse(t.toString().contains("secret"));
		assertFalse(r.toString().contains("secret") || r.toString().contains("someone"));
	}

	@Test
	void eachRecordingHasItsFileName() {
		assertEquals("message", ConsentNoticeAudioType.MESSAGE.fileName());
		assertEquals("guardian", ConsentNoticeAudioType.GUARDIAN.fileName());
	}
}
