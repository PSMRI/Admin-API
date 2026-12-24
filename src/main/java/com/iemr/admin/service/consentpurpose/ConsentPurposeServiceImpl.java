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
package com.iemr.admin.service.consentpurpose;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.consentpurpose.ConsentPurpose;
import com.iemr.admin.data.consentpurpose.ConsentPurposeRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeServiceLine;
import com.iemr.admin.data.consentpurpose.ConsentPurposeView;
import com.iemr.admin.data.consentpurpose.ConsentPurposeView.ServiceLineView;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeRepository;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeServiceLineRepository;

/**
 * Consent purposes in {@code db_identity.cm_purpose}, versioned: the code never changes, a change to any other field
 * adds a version, and only the newest version of a code is active (Consent-API reads the latest active version).
 * Service lines are mapped per code in {@code cm_purpose_serviceline}. A new version keeps the translations of the
 * previous one when its name and description did not change (spec 018). Each call is one transaction: a refused
 * request saves nothing.
 */
@Service
public class ConsentPurposeServiceImpl implements ConsentPurposeService {

	static final int MAX_BATCH = 100;

	private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_.:-]{1,20}$");

	private static final int NAME_MAX = 200;

	private static final int LEGAL_BASIS_MAX = 100;

	private static final int DESCRIPTION_MAX = 65535;

	private static final int USER_MAX = 50;

	private final ConsentPurposeRepository purposeRepository;

	private final ConsentPurposeServiceLineRepository serviceLineRepository;

	private final ConsentPurposeTranslationService translationService;

	public ConsentPurposeServiceImpl(ConsentPurposeRepository purposeRepository,
			ConsentPurposeServiceLineRepository serviceLineRepository,
			ConsentPurposeTranslationService translationService) {
		this.purposeRepository = purposeRepository;
		this.serviceLineRepository = serviceLineRepository;
		this.translationService = translationService;
	}

	@Override
	@Transactional
	public List<ConsentPurposeView> savePurposes(List<ConsentPurposeRequest> purposes) {
		if (purposes == null || purposes.isEmpty()) {
			throw new ConsentPurposeException("At least one purpose is required");
		}
		if (purposes.size() > MAX_BATCH) {
			throw new ConsentPurposeException("At most " + MAX_BATCH + " purposes can be saved at once");
		}
		Set<String> codes = new LinkedHashSet<>();
		Set<Integer> serviceIds = new LinkedHashSet<>();
		for (ConsentPurposeRequest request : purposes) {
			if (request == null) {
				throw new ConsentPurposeException("A purpose in the list is empty");
			}
			String code = validCode(request.getPurposeCode());
			if (!codes.add(code)) {
				throw new ConsentPurposeException("Purpose code " + code + " appears more than once");
			}
			validateFields(request);
			requireUser(request.getCreatedBy(), "createdBy");
			serviceIds.addAll(request.getServiceIDs());
		}
		List<String> existing = purposeRepository.findExistingCodes(codes);
		if (!existing.isEmpty()) {
			throw new ConsentPurposeException(
					"Purpose code already exists: " + existing.stream().sorted().collect(Collectors.joining(", ")));
		}
		Map<Integer, String> names = serviceNames(serviceIds);
		List<ConsentPurposeView> saved = new ArrayList<>();
		try {
			for (ConsentPurposeRequest request : purposes) {
				String user = request.getCreatedBy().trim();
				ConsentPurpose purpose = newVersion(request.getPurposeCode().trim(), 1, request, true, user);
				purposeRepository.save(purpose);
				List<ConsentPurposeServiceLine> lines = new ArrayList<>();
				for (Integer serviceId : new LinkedHashSet<>(request.getServiceIDs())) {
					lines.add(newServiceLine(purpose.getPurposeCode(), serviceId, names.get(serviceId), user));
				}
				serviceLineRepository.saveAll(lines);
				saved.add(view(purpose, lines));
			}
		} catch (DataIntegrityViolationException e) {
			throw new ConsentPurposeException("A purpose code was added by someone else at the same time; reload and try again");
		}
		return saved;
	}

	@Override
	@Transactional
	public ConsentPurposeView updatePurpose(ConsentPurposeRequest request) {
		if (request == null) {
			throw new ConsentPurposeException("Purpose is required");
		}
		String code = validCode(request.getPurposeCode());
		if (request.getVersion() == null) {
			throw new ConsentPurposeException("version is required");
		}
		validateFields(request);
		String user = requireUser(request.getModifiedBy(), "modifiedBy");
		ConsentPurpose latest = latest(code);
		if (!latest.getVersion().equals(request.getVersion())) {
			throw new ConsentPurposeException("Purpose " + code + " was changed by someone else (now version "
					+ latest.getVersion() + "); reload it and try again");
		}
		Map<Integer, String> names = serviceNames(new LinkedHashSet<>(request.getServiceIDs()));
		ConsentPurpose current = latest;
		if (fieldsChanged(latest, request)) {
			current = purposeRepository.save(newVersion(code, latest.getVersion() + 1, request, latest.getActive(), user));
			purposeRepository.deactivateOtherVersions(code, current.getVersion(), user);
			if (sameText(latest, request)) {
				translationService.copyTranslations(latest.getPurposeId(), current, user);
			}
		}
		return view(current, replaceServiceLines(code, names, user));
	}

	@Override
	@Transactional(readOnly = true)
	public List<ConsentPurposeView> getPurposes(Integer serviceId) {
		List<ConsentPurpose> latest = purposeRepository.findLatestVersions();
		if (latest.isEmpty()) {
			return List.of();
		}
		Map<String, List<ConsentPurposeServiceLine>> lines = serviceLineRepository
				.findByPurposeCodeInAndDeletedFalse(latest.stream().map(ConsentPurpose::getPurposeCode).toList())
				.stream().collect(Collectors.groupingBy(ConsentPurposeServiceLine::getPurposeCode));
		return latest.stream()
				.filter(p -> serviceId == null || lines.getOrDefault(p.getPurposeCode(), List.of()).stream()
						.anyMatch(l -> serviceId.equals(l.getServiceId())))
				.sorted(Comparator.comparing((ConsentPurpose p) -> !Boolean.TRUE.equals(p.getMandatory()))
						.thenComparing(ConsentPurpose::getPurposeCode))
				.map(p -> view(p, lines.getOrDefault(p.getPurposeCode(), List.of())))
				.toList();
	}

	@Override
	@Transactional
	public ConsentPurposeView setActive(String purposeCode, Boolean active, String modifiedBy) {
		String code = validCode(purposeCode);
		if (active == null) {
			throw new ConsentPurposeException("active is required");
		}
		String user = requireUser(modifiedBy, "modifiedBy");
		ConsentPurpose latest = latest(code);
		if (!active.equals(latest.getActive())) {
			latest.setActive(active);
			latest.setModifiedBy(user);
			latest = purposeRepository.save(latest);
		}
		purposeRepository.deactivateOtherVersions(code, latest.getVersion(), user);
		return view(latest, serviceLineRepository.findByPurposeCodeInAndDeletedFalse(List.of(code)));
	}

	private ConsentPurpose latest(String code) {
		return purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc(code)
				.orElseThrow(() -> new ConsentPurposeException("Purpose " + code + " does not exist"));
	}

	static String validCode(String code) {
		if (code == null || !CODE.matcher(code.trim()).matches()) {
			throw new ConsentPurposeException(
					"purposeCode is required: 1 to 20 letters, digits or _ . : - (for example P-TELE)");
		}
		return code.trim();
	}

	private static void validateFields(ConsentPurposeRequest request) {
		String code = request.getPurposeCode().trim();
		if (isBlank(request.getName()) || request.getName().trim().length() > NAME_MAX) {
			throw new ConsentPurposeException(code + ": name is required, at most " + NAME_MAX + " characters");
		}
		if (request.getDescription() != null && request.getDescription().trim().length() > DESCRIPTION_MAX) {
			throw new ConsentPurposeException(code + ": description is too long");
		}
		if (request.getLegalBasis() != null && request.getLegalBasis().trim().length() > LEGAL_BASIS_MAX) {
			throw new ConsentPurposeException(code + ": legalBasis is at most " + LEGAL_BASIS_MAX + " characters");
		}
		if (request.getIsMandatory() == null || request.getIsWithdrawable() == null) {
			throw new ConsentPurposeException(code + ": isMandatory and isWithdrawable are required");
		}
		if (request.getValidityDays() != null && request.getValidityDays() <= 0) {
			throw new ConsentPurposeException(code + ": validityDays must be more than 0, or empty for no expiry");
		}
		if (request.getServiceIDs() == null || request.getServiceIDs().isEmpty()
				|| request.getServiceIDs().stream().anyMatch(Objects::isNull)) {
			throw new ConsentPurposeException(code + ": choose at least one service line");
		}
	}

	static String requireUser(String user, String field) {
		if (isBlank(user) || user.trim().length() > USER_MAX) {
			throw new ConsentPurposeException(field + " is required, at most " + USER_MAX + " characters");
		}
		return user.trim();
	}

	/** Service line names by ID, in the order given; refuses IDs that are not in the service master. */
	private Map<Integer, String> serviceNames(Collection<Integer> serviceIds) {
		Map<Integer, String> found = new LinkedHashMap<>();
		for (Object[] row : serviceLineRepository.findServiceNames(serviceIds)) {
			found.put(((Number) row[0]).intValue(), (String) row[1]);
		}
		Map<Integer, String> names = new LinkedHashMap<>();
		List<Integer> unknown = new ArrayList<>();
		for (Integer id : serviceIds) {
			if (found.containsKey(id)) {
				names.put(id, found.get(id));
			} else {
				unknown.add(id);
			}
		}
		if (!unknown.isEmpty()) {
			throw new ConsentPurposeException("Unknown service line ID(s): "
					+ unknown.stream().map(String::valueOf).collect(Collectors.joining(", ")));
		}
		return names;
	}

	private static boolean fieldsChanged(ConsentPurpose latest, ConsentPurposeRequest request) {
		return !Objects.equals(latest.getName(), request.getName().trim())
				|| !Objects.equals(latest.getDescription(), trimToNull(request.getDescription()))
				|| !Objects.equals(latest.getLegalBasis(), trimToNull(request.getLegalBasis()))
				|| !Objects.equals(latest.getMandatory(), request.getIsMandatory())
				|| !Objects.equals(latest.getWithdrawable(), request.getIsWithdrawable())
				|| !Objects.equals(latest.getValidityDays(), request.getValidityDays());
	}

	/** Name and description unchanged: the translations of the previous version still apply (spec 018). */
	private static boolean sameText(ConsentPurpose latest, ConsentPurposeRequest request) {
		return Objects.equals(latest.getName(), request.getName().trim())
				&& Objects.equals(latest.getDescription(), trimToNull(request.getDescription()));
	}

	private static ConsentPurpose newVersion(String code, int version, ConsentPurposeRequest request, Boolean active,
			String user) {
		ConsentPurpose purpose = new ConsentPurpose();
		purpose.setPurposeCode(code);
		purpose.setVersion(version);
		purpose.setName(request.getName().trim());
		purpose.setDescription(trimToNull(request.getDescription()));
		purpose.setLegalBasis(trimToNull(request.getLegalBasis()));
		purpose.setMandatory(request.getIsMandatory());
		purpose.setWithdrawable(request.getIsWithdrawable());
		purpose.setValidityDays(request.getValidityDays());
		purpose.setActive(active);
		purpose.setCreatedBy(user);
		purpose.setDeleted(false);
		return purpose;
	}

	/** Makes the code's service lines exactly {@code names}: adds, restores or soft-deletes rows as needed. */
	private List<ConsentPurposeServiceLine> replaceServiceLines(String code, Map<Integer, String> names, String user) {
		List<ConsentPurposeServiceLine> existing = serviceLineRepository.findByPurposeCode(code);
		Map<Integer, ConsentPurposeServiceLine> byService = new LinkedHashMap<>();
		List<ConsentPurposeServiceLine> changed = new ArrayList<>();
		for (ConsentPurposeServiceLine line : existing) {
			byService.put(line.getServiceId(), line);
			if (!names.containsKey(line.getServiceId()) && !Boolean.TRUE.equals(line.getDeleted())) {
				line.setDeleted(true);
				line.setModifiedBy(user);
				changed.add(line);
			}
		}
		List<ConsentPurposeServiceLine> current = new ArrayList<>();
		names.forEach((serviceId, name) -> {
			ConsentPurposeServiceLine line = byService.get(serviceId);
			if (line == null) {
				line = newServiceLine(code, serviceId, name, user);
				changed.add(line);
			} else if (Boolean.TRUE.equals(line.getDeleted()) || !name.equals(line.getServiceLine())) {
				line.setDeleted(false);
				line.setServiceLine(name);
				line.setModifiedBy(user);
				changed.add(line);
			}
			current.add(line);
		});
		serviceLineRepository.saveAll(changed);
		return current;
	}

	private static ConsentPurposeServiceLine newServiceLine(String code, Integer serviceId, String name, String user) {
		ConsentPurposeServiceLine line = new ConsentPurposeServiceLine();
		line.setPurposeCode(code);
		line.setServiceId(serviceId);
		line.setServiceLine(name);
		line.setCreatedBy(user);
		line.setDeleted(false);
		return line;
	}

	private static ConsentPurposeView view(ConsentPurpose p, List<ConsentPurposeServiceLine> lines) {
		List<ServiceLineView> serviceLines = lines.stream()
				.sorted(Comparator.comparing(ConsentPurposeServiceLine::getServiceId))
				.map(l -> new ServiceLineView(l.getServiceId(), l.getServiceLine())).toList();
		return new ConsentPurposeView(p.getPurposeCode(), p.getVersion(), p.getName(), p.getDescription(),
				p.getLegalBasis(), p.getMandatory(), p.getWithdrawable(), p.getValidityDays(), p.getActive(),
				serviceLines, p.getCreatedBy(), p.getCreatedDate(), p.getModifiedBy(), p.getLastModDate());
	}

	private static String trimToNull(String value) {
		return isBlank(value) ? null : value.trim();
	}

	private static boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}
}
