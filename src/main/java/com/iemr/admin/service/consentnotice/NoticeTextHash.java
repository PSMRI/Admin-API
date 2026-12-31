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
package com.iemr.admin.service.consentnotice;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;

/**
 * The {@code TextHash} of a consent message, version 2 (same algorithm as Consent-API {@code NoticeTextHash}): SHA-256
 * (hex) of body, data items, retention, recipients, withdrawal info, grievance info, patient declaration and guardian
 * message, joined with a newline, empty ({@code null}) sections skipped. Consent-API recomputes it on publish.
 */
public final class NoticeTextHash {

	/** {@code TextHashVersion} of a hash computed here. */
	public static final int VERSION = 2;

	private NoticeTextHash() {
	}

	/** The version 2 hash of a row's text. */
	public static String of(ConsentNoticeTranslation t) {
		return sha256Hex(Stream.of(t.getBody(), t.getDataItems(), t.getRetention(), t.getRecipients(),
				t.getWithdrawalInfo(), t.getGrievanceInfo(), t.getDeclaration(), t.getRepresentativeDeclaration())
				.filter(Objects::nonNull).collect(Collectors.joining("\n")).getBytes(StandardCharsets.UTF_8));
	}

	/** Sets the row's {@code TextHash} and {@code TextHashVersion}. */
	public static void apply(ConsentNoticeTranslation t) {
		t.setTextHash(of(t));
		t.setTextHashVersion(VERSION);
	}

	/** SHA-256 of {@code bytes}, 64 lower-case hex characters. */
	public static String sha256Hex(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}
}
