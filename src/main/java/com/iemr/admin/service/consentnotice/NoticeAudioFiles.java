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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentnotice.ConsentNotice;
import com.iemr.admin.data.consentnotice.ConsentNoticeAudioType;
import com.iemr.admin.data.consentnotice.ConsentNoticeTranslation;

/**
 * The recording rules shared by {@code uploadAudio}, {@code deleteAudio} and {@code saveLanguage}: audio type, file
 * checks (content type, size, SHA-256), the stored name
 * {@code <noticeVersionId>/<languageCode>-<audioType>-<first 12 hex of sha256>.<ext>}, the text a recording needs,
 * and deleting files only once they are no longer used. File bytes are never logged.
 */
@Component
public class NoticeAudioFiles {

	/** Accepted content types and the file extension each is stored with. */
	static final Map<String, String> EXTENSIONS = Map.of("audio/mpeg", "mp3", "audio/mp4", "m4a", "audio/x-m4a", "m4a",
			"audio/ogg", "ogg", "audio/webm", "webm", "audio/wav", "wav", "audio/x-wav", "wav");

	private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");

	private static final int SHA_PREFIX = 12;

	private final ConsentAudioStore store;

	public NoticeAudioFiles(ConsentAudioStore store) {
		this.store = store;
	}

	/** A checked recording: its bytes, SHA-256 (lower-case hex) and file extension. */
	record CheckedAudio(byte[] bytes, String sha256, String extension) {
	}

	static ConsentNoticeAudioType audioType(String audioType) {
		try {
			return ConsentNoticeAudioType.valueOf(audioType.trim().toUpperCase(Locale.ROOT));
		} catch (RuntimeException e) {
			throw new ConsentNoticeException("audioType is MESSAGE, DECLARATION or GUARDIAN");
		}
	}

	/** {@code true} when a file part was sent with content. */
	static boolean sent(MultipartFile file) {
		return file != null && !file.isEmpty();
	}

	/**
	 * Checks a recording: content type, size and that {@code sha256} (named {@code shaField} in messages) is the
	 * SHA-256 of its bytes.
	 */
	CheckedAudio check(MultipartFile file, String sha256, String fileField, String shaField) {
		if (!sent(file)) {
			throw new ConsentNoticeException(fileField + " is required");
		}
		String contentType = file.getContentType() == null ? ""
				: file.getContentType().split(";")[0].trim().toLowerCase(Locale.ROOT);
		String extension = EXTENSIONS.get(contentType);
		if (extension == null) {
			throw new ConsentNoticeException(fileField + " must be mp3, m4a, ogg, webm or wav (audio/mpeg, audio/mp4, "
					+ "audio/x-m4a, audio/ogg, audio/webm, audio/wav or audio/x-wav)");
		}
		String expected = sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT);
		if (!SHA256.matcher(expected).matches()) {
			throw new ConsentNoticeException(shaField + " is required: the SHA-256 of " + fileField
					+ ", 64 hex characters");
		}
		if (file.getSize() > store.maxBytes()) {
			throw tooLarge(fileField);
		}
		byte[] bytes;
		try {
			bytes = file.getBytes();
		} catch (IOException e) {
			throw new UncheckedIOException("Recording not read", e);
		}
		if (bytes.length > store.maxBytes()) {
			throw tooLarge(fileField);
		}
		if (!expected.equals(NoticeTextHash.sha256Hex(bytes))) {
			throw new ConsentNoticeException(shaField + " does not match " + fileField + "; upload it again");
		}
		return new CheckedAudio(bytes, expected, extension);
	}

	private ConsentNoticeException tooLarge(String fileField) {
		return new ConsentNoticeException(fileField + " is larger than " + store.maxBytes() + " bytes");
	}

	/** The message must have the text the recording reads out. */
	static void requireText(ConsentNoticeTranslation row, ConsentLanguage language, ConsentNoticeAudioType type) {
		if (ConsentNoticeSupport.isBlank(type.text(row))) {
			throw new ConsentNoticeException("The " + language.getLanguageName() + " message has no "
					+ (type == ConsentNoticeAudioType.MESSAGE ? "consent message"
							: type == ConsentNoticeAudioType.DECLARATION ? "patient declaration" : "guardian message")
					+ " to record");
		}
	}

	/** Writes a checked recording for a message of the draft and returns its reference (relative path). */
	String write(ConsentNotice draft, ConsentLanguage language, ConsentNoticeAudioType type, CheckedAudio audio) {
		String audioRef = draft.getNoticeVersionId() + "/" + language.getLanguageCode() + "-" + type.fileName() + "-"
				+ audio.sha256().substring(0, SHA_PREFIX) + "." + audio.extension();
		try {
			store.write(audioRef, audio.bytes());
		} catch (IOException e) {
			throw new UncheckedIOException("Recording not stored", e);
		}
		return audioRef;
	}

	/**
	 * Deletes {@code old} when it is no longer used ({@code old} differs from {@code current}), only inside this
	 * draft's own directory: files of other versions are never touched.
	 */
	void deleteReplaced(ConsentNotice draft, String old, String current) {
		if (old != null && !old.equals(current) && old.startsWith(draft.getNoticeVersionId() + "/")) {
			store.delete(old);
		}
	}

	/** Runs {@code onCommit} after the transaction commits, {@code onRollback} if it does not; now without one. */
	static void afterCompletion(Runnable onCommit, Runnable onRollback) {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			onCommit.run();
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status == STATUS_COMMITTED) {
					onCommit.run();
				} else {
					onRollback.run();
				}
			}
		});
	}
}
