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

import org.springframework.web.multipart.MultipartFile;

import lombok.Data;
import lombok.ToString;

/**
 * The multipart form of {@code saveLanguage}: the message (project, context, language, user and, except for English,
 * the text), up to three recordings each with its SHA-256, and the recordings to remove.
 */
@Data
public class ConsentNoticeLanguageRequest {

	private ConsentNoticeRequest message;

	@ToString.Exclude
	private MultipartFile messageAudio;

	private String messageAudioSha256;

	@ToString.Exclude
	private MultipartFile declarationAudio;

	private String declarationAudioSha256;

	@ToString.Exclude
	private MultipartFile guardianAudio;

	private String guardianAudioSha256;

	/** Comma-separated audio types to remove: MESSAGE, DECLARATION, GUARDIAN. */
	private String removeAudio;
}
