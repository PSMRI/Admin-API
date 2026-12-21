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
package com.iemr.admin.data.consentnotice;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * The three recordings of a consent message (AMRIT-DB V46): the consent message ({@code AudioRef}), the patient
 * declaration ({@code DeclarationAudioRef}) and the guardian message ({@code RepresentativeDeclarationAudioRef}).
 * Each knows the text it records, its file reference and its SHA-256 on a {@link ConsentNoticeTranslation}.
 */
public enum ConsentNoticeAudioType {

	MESSAGE(ConsentNoticeTranslation::getBody, ConsentNoticeTranslation::getAudioRef,
			ConsentNoticeTranslation::setAudioRef, ConsentNoticeTranslation::setAudioSha256),

	DECLARATION(ConsentNoticeTranslation::getDeclaration, ConsentNoticeTranslation::getDeclarationAudioRef,
			ConsentNoticeTranslation::setDeclarationAudioRef, ConsentNoticeTranslation::setDeclarationAudioSha256),

	GUARDIAN(ConsentNoticeTranslation::getRepresentativeDeclaration,
			ConsentNoticeTranslation::getRepresentativeDeclarationAudioRef,
			ConsentNoticeTranslation::setRepresentativeDeclarationAudioRef,
			ConsentNoticeTranslation::setRepresentativeDeclarationAudioSha256);

	private final Function<ConsentNoticeTranslation, String> text;

	private final Function<ConsentNoticeTranslation, String> ref;

	private final BiConsumer<ConsentNoticeTranslation, String> refSetter;

	private final BiConsumer<ConsentNoticeTranslation, String> shaSetter;

	ConsentNoticeAudioType(Function<ConsentNoticeTranslation, String> text,
			Function<ConsentNoticeTranslation, String> ref, BiConsumer<ConsentNoticeTranslation, String> refSetter,
			BiConsumer<ConsentNoticeTranslation, String> shaSetter) {
		this.text = text;
		this.ref = ref;
		this.refSetter = refSetter;
		this.shaSetter = shaSetter;
	}

	/** The text this recording reads out, {@code null} when the message has none. */
	public String text(ConsentNoticeTranslation row) {
		return text.apply(row);
	}

	/** The stored file reference (relative path), {@code null} when there is no recording. */
	public String ref(ConsentNoticeTranslation row) {
		return ref.apply(row);
	}

	/** Sets the recording's file reference and SHA-256 (both {@code null} to remove it). */
	public void set(ConsentNoticeTranslation row, String audioRef, String sha256) {
		refSetter.accept(row, audioRef);
		shaSetter.accept(row, sha256);
	}

	/** The name used in file names: {@code message}, {@code declaration}, {@code guardian}. */
	public String fileName() {
		return name().toLowerCase(Locale.ROOT);
	}
}
