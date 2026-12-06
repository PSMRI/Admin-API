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
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iemr.admin.model.ssdsync.SsdAnm;
import com.iemr.admin.model.ssdsync.SsdAnmList;

/**
 * Calls the Assam NHM SSD portal ANM / CHO list API (header x-api-key).
 * The API ignores dist_id / page / limit and returns the whole state (~2.3 MB),
 * so the list is cached in memory for ssd.anm.cache-minutes.
 */
@Component
public class SsdAnmClient {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Value("${ssd.api.anm-cho-list-url:https://nhmssd.assam.gov.in/APPMS_2024_25/api/api_updated_anm_cho_list.php}")
	private String listUrl;

	@Value("${ssd.api.key:}")
	private String apiKey;

	@Value("${ssd.api.timeout-seconds:60}")
	private int timeoutSeconds;

	@Value("${ssd.anm.cache-minutes:15}")
	private int cacheMinutes;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

	private final ObjectMapper mapper = new ObjectMapper()
			.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

	private volatile List<SsdAnm> cached;
	private volatile long cachedAt;

	/** Whole SSD ANM / CHO list (cached). refresh = true reloads it from SSD. */
	public synchronized List<SsdAnm> fetchAll(boolean refresh) {
		long maxAge = Math.max(0, cacheMinutes) * 60_000L;
		if (!refresh && cached != null && System.currentTimeMillis() - cachedAt < maxAge) {
			return cached;
		}
		if (apiKey == null || apiKey.isBlank()) {
			throw new SsdSyncException("SSD API key is not configured (ssd.api.key)");
		}
		HttpRequest request = HttpRequest.newBuilder(URI.create(listUrl)).timeout(Duration.ofSeconds(timeoutSeconds))
				.header("x-api-key", apiKey).header("Accept", "application/json").GET().build();
		HttpResponse<String> response;
		try {
			response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new SsdSyncException("SSD portal call was interrupted");
		} catch (Exception e) {
			logger.error("SSD ANM/CHO list call failed", e);
			throw new SsdSyncException("SSD portal is not reachable: " + e.getClass().getSimpleName());
		}
		if (response.statusCode() != 200) {
			throw new SsdSyncException("SSD portal returned HTTP " + response.statusCode());
		}
		SsdAnmList body;
		try {
			body = mapper.readValue(response.body(), SsdAnmList.class);
		} catch (Exception e) {
			logger.error("SSD ANM/CHO list could not be read", e);
			throw new SsdSyncException("SSD portal response is not valid JSON");
		}
		if (body == null || !"SUCCESS".equalsIgnoreCase(body.getStatus())) {
			throw new SsdSyncException("SSD portal returned status " + (body == null ? "empty"
					: body.getStatus() + (body.getMessage() == null ? "" : " - " + body.getMessage())));
		}
		cached = body.getData() == null ? Collections.emptyList() : Collections.unmodifiableList(body.getData());
		cachedAt = System.currentTimeMillis();
		logger.info("SSD ANM/CHO list loaded: " + cached.size() + " records");
		return cached;
	}

	/** When the cached list was loaded (epoch millis), 0 if never. */
	public long getCachedAt() {
		return cached == null ? 0 : cachedAt;
	}
}
