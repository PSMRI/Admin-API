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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The directory of the consent message recordings ({@code consent-notice.audio-path}): the directory Consent-API
 * serves as {@code consent.notice.audio-base-url}. Paths are relative to it and can never leave it.
 */
@Component
public class ConsentAudioStore {

	/** Largest recording by default: 5 MB. */
	public static final long DEFAULT_MAX_BYTES = 5_242_880L;

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getName());

	private final Path root;

	private final long maxBytes;

	public ConsentAudioStore(@Value("${consent-notice.audio-path:}") String audioPath,
			@Value("${consent-notice.audio-max-bytes:" + DEFAULT_MAX_BYTES + "}") long maxBytes) {
		this.root = audioPath == null || audioPath.isBlank() ? null
				: Paths.get(audioPath.trim()).toAbsolutePath().normalize();
		this.maxBytes = maxBytes > 0 ? maxBytes : DEFAULT_MAX_BYTES;
	}

	/** The largest recording accepted, in bytes. */
	public long maxBytes() {
		return maxBytes;
	}

	/** Writes a recording (replacing a file of the same name, which has the same content). */
	public void write(String relativePath, byte[] bytes) throws IOException {
		Path target = resolve(relativePath);
		Files.createDirectories(target.getParent());
		Files.write(target, bytes);
	}

	/** Deletes a recording if it exists; a failure is logged (class name only) and ignored. */
	public void delete(String relativePath) {
		try {
			Files.deleteIfExists(resolve(relativePath));
		} catch (IOException | RuntimeException e) {
			logger.warn("Consent recording not deleted ({})", e.getClass().getSimpleName());
		}
	}

	/** The absolute path of a relative one; refuses when no directory is set or the path leaves it. */
	Path resolve(String relativePath) {
		if (root == null) {
			throw new ConsentNoticeException("Recordings cannot be stored: consent-notice.audio-path is not set");
		}
		Path path = root.resolve(relativePath == null ? "" : relativePath).normalize();
		if (!path.startsWith(root) || path.equals(root)) {
			throw new ConsentNoticeException("Invalid recording path");
		}
		return path;
	}
}
