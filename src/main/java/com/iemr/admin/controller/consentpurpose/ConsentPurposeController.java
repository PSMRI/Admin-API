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
package com.iemr.admin.controller.consentpurpose;

import java.util.Arrays;

import javax.ws.rs.core.MediaType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.LongSerializationPolicy;

import com.iemr.admin.data.consentpurpose.ConsentPurposeActionRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationRequest;
import com.iemr.admin.service.consentpurpose.ConsentPurposeException;
import com.iemr.admin.service.consentpurpose.ConsentPurposeService;
import com.iemr.admin.service.consentpurpose.ConsentPurposeTranslationService;
import com.iemr.admin.utils.mapper.InputMapper;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;

/**
 * Consent purpose master for Admin-UI (Consent-API spec 015): save all, update, get and activate/deactivate the
 * purposes stored in {@code db_identity.cm_purpose}, with the service lines each applies to, and their names and
 * descriptions in the other consent languages (spec 018). A refused request
 * answers status 5000 with the reason in {@code errorMessage}.
 */
@RestController
@RequestMapping(value = "/consentPurpose")
public class ConsentPurposeController {

	/** Same settings as {@code OutputMapper.gsonWithoutExpose()}, without depending on its lazy static set-up. */
	private static final Gson OUT = new GsonBuilder().setDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
			.setLongSerializationPolicy(LongSerializationPolicy.STRING).serializeNulls().create();

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getName());

	private final ConsentPurposeService purposeService;

	private final ConsentPurposeTranslationService translationService;

	public ConsentPurposeController(ConsentPurposeService purposeService,
			ConsentPurposeTranslationService translationService) {
		this.purposeService = purposeService;
		this.translationService = translationService;
	}

	@Operation(summary = "Save new consent purposes (all or none), each with its service lines")
	@RequestMapping(value = "/savePurposes", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String savePurposes(@RequestBody String request) {
		OutputResponse response = new OutputResponse();
		try {
			ConsentPurposeRequest[] purposes = InputMapper.gson().fromJson(request, ConsentPurposeRequest[].class);
			response.setResponse(
					OUT.toJson(purposeService.savePurposes(purposes == null ? null : Arrays.asList(purposes))));
		} catch (Exception e) {
			fail(response, "savePurposes", e);
		}
		return response.toString();
	}

	@Operation(summary = "Update a consent purpose from the version that was loaded (a changed field adds a version)")
	@RequestMapping(value = "/updatePurpose", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String updatePurpose(@RequestBody String request) {
		OutputResponse response = new OutputResponse();
		try {
			ConsentPurposeRequest purpose = InputMapper.gson().fromJson(request, ConsentPurposeRequest.class);
			response.setResponse(OUT.toJson(purposeService.updatePurpose(purpose)));
		} catch (Exception e) {
			fail(response, "updatePurpose", e);
		}
		return response.toString();
	}

	@Operation(summary = "Get the latest version of every consent purpose, optionally for one service line")
	@RequestMapping(value = "/getPurposes", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String getPurposes(@RequestBody(required = false) String request) {
		OutputResponse response = new OutputResponse();
		try {
			ConsentPurposeActionRequest filter = request == null ? null
					: InputMapper.gson().fromJson(request, ConsentPurposeActionRequest.class);
			response.setResponse(
					OUT.toJson(purposeService.getPurposes(filter == null ? null : filter.getServiceID())));
		} catch (Exception e) {
			fail(response, "getPurposes", e);
		}
		return response.toString();
	}

	@Operation(summary = "Activate or deactivate a consent purpose (inactive: shown on no consent screen)")
	@RequestMapping(value = "/activatePurpose", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String activatePurpose(@RequestBody String request) {
		OutputResponse response = new OutputResponse();
		try {
			ConsentPurposeActionRequest action = InputMapper.gson().fromJson(request,
					ConsentPurposeActionRequest.class);
			if (action == null) {
				throw new ConsentPurposeException("purposeCode, active and modifiedBy are required");
			}
			response.setResponse(OUT.toJson(
					purposeService.setActive(action.getPurposeCode(), action.getActive(), action.getModifiedBy())));
		} catch (Exception e) {
			fail(response, "activatePurpose", e);
		}
		return response.toString();
	}

	@Operation(summary = "Get the name and description of the latest version of a purpose in each other language")
	@RequestMapping(value = "/getTranslations", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String getTranslations(@RequestBody(required = false) String request) {
		OutputResponse response = new OutputResponse();
		try {
			ConsentPurposeTranslationRequest body = request == null ? null
					: InputMapper.gson().fromJson(request, ConsentPurposeTranslationRequest.class);
			response.setResponse(
					OUT.toJson(translationService.getTranslations(body == null ? null : body.getPurposeCode())));
		} catch (Exception e) {
			fail(response, "getTranslations", e);
		}
		return response.toString();
	}

	@Operation(summary = "Save the name and description of the latest version of a purpose in other languages")
	@RequestMapping(value = "/saveTranslations", headers = "Authorization", method = RequestMethod.POST,
			produces = MediaType.APPLICATION_JSON)
	public String saveTranslations(@RequestBody(required = false) String request) {
		OutputResponse response = new OutputResponse();
		try {
			ConsentPurposeTranslationRequest body = request == null ? null
					: InputMapper.gson().fromJson(request, ConsentPurposeTranslationRequest.class);
			response.setResponse(OUT.toJson(translationService.saveTranslations(body)));
		} catch (Exception e) {
			fail(response, "saveTranslations", e);
		}
		return response.toString();
	}

	private void fail(OutputResponse response, String endpoint, Exception e) {
		if (e instanceof ConsentPurposeException) {
			logger.warn("Consent purpose {} refused", endpoint);
			response.setError(OutputResponse.GENERIC_FAILURE, e.getMessage());
		} else {
			logger.error("Consent purpose {} failed ({})", endpoint, e.getClass().getSimpleName());
			response.setError(e);
		}
	}
}
