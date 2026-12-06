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
package com.iemr.admin.service.ssdsync;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iemr.admin.model.ssdsync.SsdAshaPage;

/**
 * Calls the Assam NHM SSD portal ASHA list API:
 * GET {ssd.api.asha-list-url}?dist_id=&page=&limit= with header x-api-key.
 */
@Component
public class SsdAshaClient {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Value("${ssd.api.asha-list-url:https://nhmssd.assam.gov.in/APPMS_2024_25/api/api_updated_asha_list.php}")
	private String ashaListUrl;

	@Value("${ssd.api.key:}")
	private String apiKey;

	@Value("${ssd.api.timeout-seconds:60}")
	private int timeoutSeconds;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

	private final ObjectMapper mapper = new ObjectMapper()
			.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

	public SsdAshaPage fetchPage(int distId, int page, int limit) {
		if (apiKey == null || apiKey.isBlank()) {
			throw new SsdSyncException("SSD API key is not configured (ssd.api.key)");
		}
		String url = ashaListUrl + "?dist_id=" + enc(distId) + "&page=" + enc(page) + "&limit=" + enc(limit);
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
				.header("x-api-key", apiKey).header("Accept", "application/json").GET().build();
		HttpResponse<String> response;
		try {
			response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SsdSyncException("SSD portal call was interrupted");
		} catch (Exception e) {
			logger.error("SSD portal call failed for dist_id " + distId + " page " + page, e);
			throw new SsdSyncException("SSD portal is not reachable: " + e.getClass().getSimpleName());
		}
		if (response.statusCode() != 200) {
			throw new SsdSyncException("SSD portal returned HTTP " + response.statusCode());
		}
		SsdAshaPage body;
		try {
			body = mapper.readValue(response.body(), SsdAshaPage.class);
		} catch (Exception e) {
			logger.error("SSD portal response could not be read for dist_id " + distId + " page " + page, e);
			throw new SsdSyncException("SSD portal response is not valid JSON");
		}
		if (body == null || !"SUCCESS".equalsIgnoreCase(body.getStatus())) {
			throw new SsdSyncException("SSD portal returned status " + (body == null ? "empty"
					: body.getStatus() + (body.getMessage() == null ? "" : " - " + body.getMessage())));
		}
		return body;
	}

	private static String enc(int v) {
		return URLEncoder.encode(String.valueOf(v), StandardCharsets.UTF_8);
	}
}
