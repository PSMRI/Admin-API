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
package com.iemr.admin.service.consentpurpose;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.consentnotice.ConsentLanguage;
import com.iemr.admin.data.consentpurpose.ConsentPurpose;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslation;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationView;
import com.iemr.admin.repository.consentnotice.ConsentLanguageRepository;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeRepository;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeTranslationRepository;

/**
 * Purpose translations in {@code db_identity.cm_purpose_translation}, one row per purpose version and language
 * (English stays in {@code cm_purpose}). Saving upserts per language for the latest version; languages not sent are
 * kept. Each call is one transaction: a refused request saves nothing.
 */
@Service
public class ConsentPurposeTranslationServiceImpl implements ConsentPurposeTranslationService {

	private static final String ENGLISH = "en";

	private static final int NAME_MAX = 200;

	private static final int DESCRIPTION_MAX = 65535;

	private final ConsentPurposeRepository purposeRepository;

	private final ConsentPurposeTranslationRepository translationRepository;

	private final ConsentLanguageRepository languageRepository;

	public ConsentPurposeTranslationServiceImpl(ConsentPurposeRepository purposeRepository,
			ConsentPurposeTranslationRepository translationRepository, ConsentLanguageRepository languageRepository) {
		this.purposeRepository = purposeRepository;
		this.translationRepository = translationRepository;
		this.languageRepository = languageRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public List<ConsentPurposeTranslationView> getTranslations(String purposeCode) {
		String code = ConsentPurposeServiceImpl.validCode(purposeCode);
		ConsentPurpose latest = purposeRepository.findTopByPurposeCodeAndDeletedFalseOrderByVersionDesc(code)
				.orElseThrow(() -> new ConsentPurposeException("Purpose " + code + " does not exist"));
		return views(translationRepository.findByPurposeIdAndDeletedFalse(latest.getPurposeId()));
	}

	@Override
	@Transactional
	public List<ConsentPurposeTranslationView> saveTranslations(ConsentPurposeTranslationRequest request) {
		if (request == null) {
			throw new ConsentPurposeException("purposeCode, createdBy and translations are required");
		}
		String code = ConsentPurposeServiceImpl.validCode(request.getPurposeCode());
		String user = ConsentPurposeServiceImpl.requireUser(request.getCreatedBy(), "createdBy");
		Map<String, ConsentPurposeTranslationView> wanted = validTranslations(request.getTranslations());
		ConsentPurpose latest = purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc(code)
				.orElseThrow(() -> new ConsentPurposeException("Purpose " + code + " does not exist"));
		Map<String, ConsentPurposeTranslation> existing = translationRepository.findByPurposeId(latest.getPurposeId())
				.stream().collect(Collectors.toMap(ConsentPurposeTranslation::getLanguageCode, Function.identity(),
						(a, b) -> a, LinkedHashMap::new));
		List<ConsentPurposeTranslation> changed = new ArrayList<>();
		wanted.forEach((language, item) -> {
			ConsentPurposeTranslation row = existing.get(language);
			if (row == null) {
				row = newRow(latest, language, user);
				existing.put(language, row);
			} else {
				row.setModifiedBy(user);
			}
			row.setName(item.getName().trim());
			row.setDescription(trimToNull(item.getDescription()));
			row.setDeleted(false);
			changed.add(row);
		});
		try {
			translationRepository.saveAll(changed);
		} catch (DataIntegrityViolationException e) {
			throw new ConsentPurposeException("A translation was added by someone else at the same time; reload it");
		}
		return views(existing.values().stream().filter(t -> !Boolean.TRUE.equals(t.getDeleted())).toList());
	}

	@Override
	@Transactional
	public void copyTranslations(Long fromPurposeId, ConsentPurpose to, String user) {
		List<ConsentPurposeTranslation> copies = translationRepository.findByPurposeIdAndDeletedFalse(fromPurposeId)
				.stream().map(t -> {
					ConsentPurposeTranslation copy = newRow(to, t.getLanguageCode(), user);
					copy.setName(t.getName());
					copy.setDescription(t.getDescription());
					return copy;
				}).toList();
		if (!copies.isEmpty()) {
			translationRepository.saveAll(copies);
		}
	}

	/** The translations by language code; refuses English, repeats, unknown languages and invalid texts. */
	private Map<String, ConsentPurposeTranslationView> validTranslations(List<ConsentPurposeTranslationView> items) {
		if (items == null || items.isEmpty()) {
			throw new ConsentPurposeException("At least one translation is required");
		}
		Map<String, ConsentPurposeTranslationView> byLanguage = new LinkedHashMap<>();
		for (ConsentPurposeTranslationView item : items) {
			if (item == null || item.getLanguageCode() == null || item.getLanguageCode().isBlank()) {
				throw new ConsentPurposeException("Every translation needs a languageCode");
			}
			String language = item.getLanguageCode().trim().toLowerCase(Locale.ROOT);
			if (ENGLISH.equals(language)) {
				throw new ConsentPurposeException("English is the purpose itself; change it with updatePurpose");
			}
			if (byLanguage.put(language, item) != null) {
				throw new ConsentPurposeException("Language " + language + " appears more than once");
			}
			if (item.getName() == null || item.getName().isBlank() || item.getName().trim().length() > NAME_MAX) {
				throw new ConsentPurposeException(language + ": name is required, at most " + NAME_MAX + " characters");
			}
			if (item.getDescription() != null && item.getDescription().trim().length() > DESCRIPTION_MAX) {
				throw new ConsentPurposeException(language + ": description is too long");
			}
		}
		Set<String> known = languageRepository.findByLanguageCodeInAndActiveTrueAndDeletedFalse(byLanguage.keySet())
				.stream().map(ConsentLanguage::getLanguageCode).collect(Collectors.toSet());
		List<String> unknown = byLanguage.keySet().stream().filter(l -> !known.contains(l)).sorted().toList();
		if (!unknown.isEmpty()) {
			throw new ConsentPurposeException("Not an active consent language: " + String.join(", ", unknown));
		}
		return byLanguage;
	}

	private static ConsentPurposeTranslation newRow(ConsentPurpose purpose, String language, String user) {
		ConsentPurposeTranslation row = new ConsentPurposeTranslation();
		row.setPurposeId(purpose.getPurposeId());
		row.setPurposeCode(purpose.getPurposeCode());
		row.setLanguageCode(language);
		row.setCreatedBy(user);
		row.setDeleted(false);
		return row;
	}

	private static List<ConsentPurposeTranslationView> views(List<ConsentPurposeTranslation> rows) {
		return rows.stream().sorted(Comparator.comparing(ConsentPurposeTranslation::getLanguageCode))
				.map(t -> new ConsentPurposeTranslationView(t.getLanguageCode(), t.getName(), t.getDescription()))
				.toList();
	}

	private static String trimToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}
}
