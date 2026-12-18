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
package com.iemr.admin.service.incentive;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Calls the Assam NHM SSD portal incentive activity list API (header x-api-key, same key as the
 * ASHA / ANM sync). Each activity: activity_id (our m_incentive_activity.state_activity_code),
 * activity_name, purpose, component_id, incentive_amount_to_asha, status.
 */
@Component
public class SsdActivityClient {

	private static final Logger LOG = LoggerFactory.getLogger(SsdActivityClient.class);

	@Value("${ssd.api.activity-list-url:https://nhmssd.assam.gov.in/APPMS_2024_25/api/api_updated_activity_list.php}")
	private String listUrl;

	@Value("${ssd.api.key:}")
	private String apiKey;

	@Value("${ssd.api.timeout-seconds:60}")
	private int timeoutSeconds;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
	private final ObjectMapper mapper = new ObjectMapper();

	/** The SSD activity list as maps: ssdActivityId, activityName, purpose, componentId, amount, status. */
	public List<Map<String, Object>> fetch() {
		if (apiKey == null || apiKey.isBlank()) {
			throw new IllegalStateException("SSD API key is not configured (ssd.api.key)");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(listUrl)).timeout(Duration.ofSeconds(timeoutSeconds))
				.header("x-api-key", apiKey).header("Accept", "application/json").GET().build();
		HttpResponse<String> response;
		try {
			response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("SSD portal call was interrupted");
		} catch (Exception e) {
			LOG.error("SSD activity list call failed", e);
			throw new IllegalStateException("SSD portal is not reachable: " + e.getClass().getSimpleName());
		}
		if (response.statusCode() != 200) {
			throw new IllegalStateException("SSD portal returned HTTP " + response.statusCode());
		}
		JsonNode body;
		try {
			body = mapper.readTree(response.body());
		} catch (Exception e) {
			throw new IllegalStateException("SSD portal response is not valid JSON");
		}
		if (body == null || !"SUCCESS".equalsIgnoreCase(body.path("status").asText())) {
			throw new IllegalStateException("SSD portal returned status "
					+ (body == null ? "empty" : body.path("status").asText() + " " + body.path("message").asText("")));
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (JsonNode a : body.path("data")) {
			if (!a.hasNonNull("activity_id")) {
				continue;
			}
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("ssdActivityId", a.path("activity_id").asInt());
			m.put("activityName", a.path("activity_name").asText("").trim());
			m.put("purpose", a.path("purpose").asText(null));
			m.put("componentId", a.hasNonNull("component_id") ? a.path("component_id").asInt() : null);
			m.put("amount", amount(a.path("incentive_amount_to_asha").asText(null)));
			String status = a.path("status").asText("");
			m.put("status", status);
			m.put("active", "active".equalsIgnoreCase(status.trim()) || "1".equals(status.trim()));
			out.add(m);
		}
		LOG.info("SSD activity list loaded: " + out.size() + " activities");
		return out;
	}

	private static Number amount(String s) {
		if (s == null || s.isBlank()) {
			return null;
		}
		try {
			double d = Double.parseDouble(s.trim());
			return d == Math.rint(d) ? (Number) (long) d : d;
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
