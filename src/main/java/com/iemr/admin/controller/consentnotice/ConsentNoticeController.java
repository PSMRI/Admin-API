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
package com.iemr.admin.controller.consentnotice;

import java.util.function.Supplier;

import javax.ws.rs.core.MediaType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.LongSerializationPolicy;

import com.iemr.admin.data.consentnotice.ConsentNoticeAudioRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeLanguageRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.service.consentnotice.ConsentNoticeAudioService;
import com.iemr.admin.service.consentnotice.ConsentNoticeException;
import com.iemr.admin.service.consentnotice.ConsentNoticeLanguageService;
import com.iemr.admin.service.consentnotice.ConsentNoticeService;
import com.iemr.admin.utils.mapper.InputMapper;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;

/**
 * Consent messages and recordings per language for Admin-UI (Consent-API spec 018): the language master, what a
 * project has per language, and the messages (other than English) and recordings of the project's draft in
 * {@code db_identity}. A refused request answers status 5000 with the reason in {@code errorMessage}.
 */
@RestController
@RequestMapping(value = "/consentNotice")
public class ConsentNoticeController {

	/** Same settings as {@code OutputMapper.gsonWithoutExpose()}, without depending on its lazy static set-up. */
	private static final Gson OUT = new GsonBuilder().setDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
			.setLongSerializationPolicy(LongSerializationPolicy.STRING).serializeNulls().create();

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getName());

	private final ConsentNoticeService noticeService;

	private final ConsentNoticeAudioService audioService;

	private final ConsentNoticeLanguageService languageService;

	public ConsentNoticeController(ConsentNoticeService noticeService, ConsentNoticeAudioService audioService,
			ConsentNoticeLanguageService languageService) {
		this.noticeService = noticeService;
		this.audioService = audioService;
		this.languageService = languageService;
	}

	@Operation(summary = "Get the active consent languages (English and Hindi are mandatory)")
	@RequestMapping(value = "/getLanguages", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String getLanguages(@RequestBody(required = false) String request) {
		return respond("getLanguages", noticeService::getLanguages);
	}

	@Operation(summary = "Get a project's draft and published consent message versions, with what each language has")
	@RequestMapping(value = "/getMessages", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String getMessages(@RequestBody(required = false) String request) {
		return respond("getMessages", () -> noticeService.getMessages(parse(request)));
	}

	@Operation(summary = "Get one consent message (DRAFT or PUBLISHED version) in one language")
	@RequestMapping(value = "/getMessage", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String getMessage(@RequestBody(required = false) String request) {
		return respond("getMessage", () -> noticeService.getMessage(parse(request)));
	}

	@Operation(summary = "Save a consent message in a language other than English into the project's draft")
	@RequestMapping(value = "/saveMessage", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String saveMessage(@RequestBody(required = false) String request) {
		return respond("saveMessage", () -> noticeService.saveMessage(parse(request)));
	}

	@Operation(summary = "Upload a recording (MESSAGE, DECLARATION or GUARDIAN) of a message of the project's draft")
	@RequestMapping(value = "/uploadAudio", headers = "Authorization", method = RequestMethod.POST,
			consumes = MediaType.MULTIPART_FORM_DATA, produces = MediaType.APPLICATION_JSON)
	public String uploadAudio(@RequestParam(value = "projectId", required = false) Integer projectId,
			@RequestParam(value = "context", required = false) String context,
			@RequestParam(value = "languageCode", required = false) String languageCode,
			@RequestParam(value = "audioType", required = false) String audioType,
			@RequestParam(value = "sha256", required = false) String sha256,
			@RequestParam(value = "createdBy", required = false) String createdBy,
			@RequestParam(value = "file", required = false) MultipartFile file) {
		return respond("uploadAudio", () -> audioService.uploadAudio(
				new ConsentNoticeAudioRequest(projectId, context, languageCode, audioType, sha256, createdBy, file)));
	}

	@Operation(summary = "Delete a recording of a message of the project's draft")
	@RequestMapping(value = "/deleteAudio", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String deleteAudio(@RequestBody(required = false) String request) {
		return respond("deleteAudio", () -> audioService.deleteAudio(parse(request)));
	}

	@Operation(summary = "Save one language of the project's draft in one call: text (not for en) and recordings")
	@RequestMapping(value = "/saveLanguage", headers = "Authorization", method = RequestMethod.POST,
			consumes = MediaType.MULTIPART_FORM_DATA, produces = MediaType.APPLICATION_JSON)
	public String saveLanguage(@RequestParam(value = "message", required = false) String message,
			@RequestParam(value = "messageAudio", required = false) MultipartFile messageAudio,
			@RequestParam(value = "messageAudioSha256", required = false) String messageAudioSha256,
			@RequestParam(value = "declarationAudio", required = false) MultipartFile declarationAudio,
			@RequestParam(value = "declarationAudioSha256", required = false) String declarationAudioSha256,
			@RequestParam(value = "guardianAudio", required = false) MultipartFile guardianAudio,
			@RequestParam(value = "guardianAudioSha256", required = false) String guardianAudioSha256,
			@RequestParam(value = "removeAudio", required = false) String removeAudio) {
		return respond("saveLanguage", () -> {
			ConsentNoticeLanguageRequest request = new ConsentNoticeLanguageRequest();
			request.setMessage(parse(message));
			request.setMessageAudio(messageAudio);
			request.setMessageAudioSha256(messageAudioSha256);
			request.setDeclarationAudio(declarationAudio);
			request.setDeclarationAudioSha256(declarationAudioSha256);
			request.setGuardianAudio(guardianAudio);
			request.setGuardianAudioSha256(guardianAudioSha256);
			request.setRemoveAudio(removeAudio);
			return languageService.saveLanguage(request);
		});
	}

	private static ConsentNoticeRequest parse(String request) {
		return request == null ? null : InputMapper.gson().fromJson(request, ConsentNoticeRequest.class);
	}

	private String respond(String endpoint, Supplier<Object> call) {
		OutputResponse response = new OutputResponse();
		try {
			response.setResponse(OUT.toJson(call.get()));
		} catch (ConsentNoticeException e) {
			logger.warn("Consent message {} refused", endpoint);
			response.setError(OutputResponse.GENERIC_FAILURE, e.getMessage());
		} catch (Exception e) {
			logger.error("Consent message {} failed ({})", endpoint, e.getClass().getSimpleName());
			response.setError(e);
		}
		return response.toString();
	}
}
