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
package com.iemr.admin.service.user;

import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.utils.config.ConfigProperties;
import com.iemr.admin.utils.http.HttpUtils;
import com.iemr.admin.utils.mapper.InputMapper;
import com.iemr.admin.utils.response.OutputResponse;

import jakarta.annotation.PostConstruct;

@Service
public class EncryptUserPassword {
	private static HttpUtils utils = new HttpUtils();

	@Value("${common-url}")
	private String commonBaseURL;

	// @Value("${encrypt-password-url}")
	// private String encryptPasswordEndpoint;

	// private static String commonBaseURL =
	// ConfigProperties.getPropertyByName("common-url");
	// private String encryptPasswordURL = commonBaseURL + "/" +
	// ConfigProperties.getPropertyByName("encrypt-password-url");

	private Logger logger = LoggerFactory.getLogger(this.getClass().getName());

	private String encryptPasswordURL;

	@PostConstruct
	public void init() {
		encryptPasswordURL = commonBaseURL + "/" +
				ConfigProperties.getPropertyByName("encrypt-password-url");
		logger.info("commonBaseURL" + encryptPasswordURL);
	}

	@Async
	public OutputResponse encryptUserCredentials(M_User1 data) {
		JSONObject request = new JSONObject();
		request.put("password", data.getPassword());
		request.put("userName", data.getUserName());
		request.put("isAdmin", true);
		logger.info("Calling " + encryptPasswordURL + " to set password for user " + data.getUserName());
		OutputResponse response = InputMapper.gson().fromJson(utils.post(encryptPasswordURL, request.toString()),
				OutputResponse.class);
		logger.info(encryptPasswordURL + " returned response " + response);
		return response;
	}

}
