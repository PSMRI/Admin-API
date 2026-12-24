package com.iemr.admin.service.consentpurpose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;

import com.iemr.admin.data.consentpurpose.ConsentPurpose;
import com.iemr.admin.data.consentpurpose.ConsentPurposeRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeServiceLine;
import com.iemr.admin.data.consentpurpose.ConsentPurposeView;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeRepository;
import com.iemr.admin.repository.consentpurpose.ConsentPurposeServiceLineRepository;

/** Unit tests for {@link ConsentPurposeServiceImpl}: validation, versioning and service-line mapping. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ConsentPurposeServiceImplTest {

	private static final int MMU = 2;

	private static final int TM = 4;

	private static final int FLW = 9;

	@Mock
	private ConsentPurposeRepository purposeRepository;

	@Mock
	private ConsentPurposeServiceLineRepository serviceLineRepository;

	@Mock
	private ConsentPurposeTranslationService translationService;

	@InjectMocks
	private ConsentPurposeServiceImpl service;

	@BeforeEach
	void setUp() {
		when(purposeRepository.save(any(ConsentPurpose.class))).thenAnswer(i -> i.getArgument(0));
		when(purposeRepository.findExistingCodes(anyCollection())).thenReturn(List.of());
		when(serviceLineRepository.findServiceNames(anyCollection())).thenAnswer(i -> {
			List<Object[]> rows = new ArrayList<>();
			for (Object id : (Collection<?>) i.getArgument(0)) {
				String name = switch ((Integer) id) {
				case MMU -> "MMU";
				case TM -> "TM";
				case FLW -> "FLW";
				default -> null;
				};
				if (name != null) {
					rows.add(new Object[] { Long.valueOf((Integer) id), name });
				}
			}
			return rows;
		});
	}

	private static ConsentPurposeRequest request(String code, Integer... serviceIds) {
		ConsentPurposeRequest r = new ConsentPurposeRequest();
		r.setPurposeCode(code);
		r.setName("Teleconsultation");
		r.setDescription("See a doctor by video");
		r.setLegalBasis("DPDP Act 2023 s.6");
		r.setIsMandatory(false);
		r.setIsWithdrawable(true);
		r.setValidityDays(365);
		r.setServiceIDs(List.of(serviceIds));
		r.setCreatedBy("admin");
		r.setModifiedBy("editor");
		return r;
	}

	private static ConsentPurpose stored(String code, int version, boolean active) {
		ConsentPurpose p = new ConsentPurpose();
		p.setPurposeCode(code);
		p.setVersion(version);
		p.setName("Teleconsultation");
		p.setDescription("See a doctor by video");
		p.setLegalBasis("DPDP Act 2023 s.6");
		p.setMandatory(false);
		p.setWithdrawable(true);
		p.setValidityDays(365);
		p.setActive(active);
		p.setCreatedBy("seed");
		return p;
	}

	private static ConsentPurposeServiceLine line(String code, int serviceId, String name, boolean deleted) {
		ConsentPurposeServiceLine l = new ConsentPurposeServiceLine();
		l.setPurposeCode(code);
		l.setServiceId(serviceId);
		l.setServiceLine(name);
		l.setDeleted(deleted);
		return l;
	}

	private String refusal(Runnable call) {
		return assertThrows(ConsentPurposeException.class, call::run).getMessage();
	}

	@SuppressWarnings("unchecked")
	private List<ConsentPurposeServiceLine> savedLines() {
		ArgumentCaptor<List<ConsentPurposeServiceLine>> captor = ArgumentCaptor.forClass(List.class);
		verify(serviceLineRepository).saveAll(captor.capture());
		return captor.getValue();
	}

	// ---- save all

	@Test
	void savesEachPurposeAsActiveVersionOneWithItsServiceLines() {
		List<ConsentPurposeView> saved = service.savePurposes(List.of(request(" P-TELE ", TM, TM, MMU)));

		ConsentPurposeView view = saved.get(0);
		assertEquals("P-TELE", view.getPurposeCode());
		assertEquals(1, view.getVersion());
		assertTrue(view.getIsActive());
		assertEquals("admin", view.getCreatedBy());
		assertEquals(List.of(MMU, TM), view.getServiceLines().stream().map(s -> s.getServiceID()).toList());
		assertEquals("TM", view.getServiceLines().get(1).getServiceName());
		assertEquals(2, savedLines().size());
	}

	@Test
	void blankDescriptionAndLegalBasisAreStoredAsNull() {
		ConsentPurposeRequest r = request("P-X", MMU);
		r.setDescription("  ");
		r.setLegalBasis(null);

		ConsentPurposeView view = service.savePurposes(List.of(r)).get(0);

		assertEquals(null, view.getDescription());
		assertEquals(null, view.getLegalBasis());
	}

	@Test
	void refusesAnEmptyOrOversizedBatchOrAnEmptyEntry() {
		assertTrue(refusal(() -> service.savePurposes(null)).contains("At least one"));
		assertTrue(refusal(() -> service.savePurposes(List.of())).contains("At least one"));
		List<ConsentPurposeRequest> many = Collections.nCopies(ConsentPurposeServiceImpl.MAX_BATCH + 1,
				request("P-X", MMU));
		assertTrue(refusal(() -> service.savePurposes(many)).contains("At most"));
		assertTrue(refusal(() -> service.savePurposes(Collections.singletonList(null))).contains("empty"));
	}

	@Test
	void refusesACodeTwiceInTheBatch() {
		String message = refusal(() -> service.savePurposes(List.of(request("P-A", MMU), request("P-A ", TM))));

		assertTrue(message.contains("P-A appears more than once"));
		verify(purposeRepository, never()).save(any());
	}

	@Test
	void refusesCodesThatAlreadyExist() {
		when(purposeRepository.findExistingCodes(anyCollection())).thenReturn(List.of("P-B", "P-A"));

		String message = refusal(() -> service.savePurposes(List.of(request("P-A", MMU), request("P-B", MMU))));

		assertEquals("Purpose code already exists: P-A, P-B", message);
		verify(purposeRepository, never()).save(any());
	}

	@Test
	void refusesUnknownServiceLines() {
		String message = refusal(() -> service.savePurposes(List.of(request("P-A", MMU, 77, 78))));

		assertEquals("Unknown service line ID(s): 77, 78", message);
	}

	@Test
	void refusesInvalidFields() {
		assertTrue(refusal(() -> service.savePurposes(List.of(request(null, MMU)))).contains("purposeCode"));
		assertTrue(refusal(() -> service.savePurposes(List.of(request("P A", MMU)))).contains("purposeCode"));
		assertTrue(refusal(() -> service.savePurposes(List.of(request("P-ABCDEFGHIJKLMNOPQRS", MMU))))
				.contains("purposeCode"));

		ConsentPurposeRequest noName = request("P-A", MMU);
		noName.setName(" ");
		assertTrue(refusal(() -> service.savePurposes(List.of(noName))).contains("name is required"));
		ConsentPurposeRequest nullName = request("P-A", MMU);
		nullName.setName(null);
		assertTrue(refusal(() -> service.savePurposes(List.of(nullName))).contains("name is required"));
		ConsentPurposeRequest longName = request("P-A", MMU);
		longName.setName("n".repeat(201));
		assertTrue(refusal(() -> service.savePurposes(List.of(longName))).contains("name is required"));

		ConsentPurposeRequest longDescription = request("P-A", MMU);
		longDescription.setDescription("d".repeat(65536));
		assertTrue(refusal(() -> service.savePurposes(List.of(longDescription))).contains("description"));

		ConsentPurposeRequest longBasis = request("P-A", MMU);
		longBasis.setLegalBasis("b".repeat(101));
		assertTrue(refusal(() -> service.savePurposes(List.of(longBasis))).contains("legalBasis"));

		ConsentPurposeRequest noMandatory = request("P-A", MMU);
		noMandatory.setIsMandatory(null);
		assertTrue(refusal(() -> service.savePurposes(List.of(noMandatory))).contains("isMandatory"));
		ConsentPurposeRequest noWithdrawable = request("P-A", MMU);
		noWithdrawable.setIsWithdrawable(null);
		assertTrue(refusal(() -> service.savePurposes(List.of(noWithdrawable))).contains("isWithdrawable"));

		ConsentPurposeRequest zeroDays = request("P-A", MMU);
		zeroDays.setValidityDays(0);
		assertTrue(refusal(() -> service.savePurposes(List.of(zeroDays))).contains("validityDays"));

		assertTrue(refusal(() -> service.savePurposes(List.of(request("P-A")))).contains("service line"));
		ConsentPurposeRequest nullLines = request("P-A", MMU);
		nullLines.setServiceIDs(null);
		assertTrue(refusal(() -> service.savePurposes(List.of(nullLines))).contains("service line"));
		ConsentPurposeRequest nullLine = request("P-A", MMU);
		nullLine.setServiceIDs(java.util.Arrays.asList(MMU, null));
		assertTrue(refusal(() -> service.savePurposes(List.of(nullLine))).contains("service line"));

		ConsentPurposeRequest noUser = request("P-A", MMU);
		noUser.setCreatedBy(" ");
		assertTrue(refusal(() -> service.savePurposes(List.of(noUser))).contains("createdBy"));
		ConsentPurposeRequest longUser = request("P-A", MMU);
		longUser.setCreatedBy("u".repeat(51));
		assertTrue(refusal(() -> service.savePurposes(List.of(longUser))).contains("createdBy"));
	}

	@Test
	void validityDaysMayBeEmpty() {
		ConsentPurposeRequest r = request("P-A", MMU);
		r.setValidityDays(null);

		assertEquals(null, service.savePurposes(List.of(r)).get(0).getValidityDays());
	}

	@Test
	void aConcurrentInsertOfTheSameCodeIsReportedAsReload() {
		when(purposeRepository.save(any(ConsentPurpose.class)))
				.thenThrow(new DataIntegrityViolationException("duplicate"));

		assertTrue(refusal(() -> service.savePurposes(List.of(request("P-A", MMU)))).contains("reload"));
	}

	// ---- update

	@Test
	void aChangedFieldAddsANewVersionAndSwitchesTheOthersOff() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(stored("P-TELE", 2, true)));
		when(serviceLineRepository.findByPurposeCode("P-TELE")).thenReturn(List.of(line("P-TELE", TM, "TM", false)));
		ConsentPurposeRequest r = request("P-TELE", TM);
		r.setVersion(2);
		r.setName("Teleconsultation (video or phone)");

		ConsentPurposeView view = service.updatePurpose(r);

		assertEquals(3, view.getVersion());
		assertTrue(view.getIsActive());
		assertEquals("Teleconsultation (video or phone)", view.getName());
		assertEquals("editor", view.getCreatedBy());
		verify(purposeRepository).deactivateOtherVersions("P-TELE", 3, "editor");
		assertTrue(savedLines().isEmpty());
		verify(translationService, never()).copyTranslations(any(), any(), anyString());
	}

	@Test
	void aNewVersionWithTheSameNameAndDescriptionKeepsTheTranslations() {
		ConsentPurpose v2 = stored("P-TELE", 2, true);
		v2.setPurposeId(42L);
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(v2));
		when(serviceLineRepository.findByPurposeCode("P-TELE")).thenReturn(List.of());
		ConsentPurposeRequest r = request("P-TELE", TM);
		r.setVersion(2);
		r.setName(" Teleconsultation ");
		r.setValidityDays(180);

		ConsentPurposeView view = service.updatePurpose(r);

		assertEquals(3, view.getVersion());
		ArgumentCaptor<ConsentPurpose> to = ArgumentCaptor.forClass(ConsentPurpose.class);
		verify(translationService).copyTranslations(eq(42L), to.capture(),
				eq("editor"));
		assertEquals(3, to.getValue().getVersion());
	}

	@Test
	void aChangedDescriptionDoesNotKeepTheTranslations() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(stored("P-TELE", 2, true)));
		when(serviceLineRepository.findByPurposeCode("P-TELE")).thenReturn(List.of());
		ConsentPurposeRequest r = request("P-TELE", TM);
		r.setVersion(2);
		r.setDescription("Video only");

		service.updatePurpose(r);

		verify(translationService, never()).copyTranslations(any(), any(), anyString());
	}

	@Test
	void anInactivePurposeStaysInactiveInItsNewVersion() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(stored("P-TELE", 1, false)));
		when(serviceLineRepository.findByPurposeCode("P-TELE")).thenReturn(List.of());
		ConsentPurposeRequest r = request("P-TELE", TM);
		r.setVersion(1);
		r.setValidityDays(180);

		ConsentPurposeView view = service.updatePurpose(r);

		assertEquals(2, view.getVersion());
		assertFalse(view.getIsActive());
	}

	@Test
	void everyPurposeFieldCountsAsAChange() {
		List<java.util.function.Consumer<ConsentPurposeRequest>> changes = List.of(
				r -> r.setDescription("Other"), r -> r.setLegalBasis("Other"), r -> r.setIsMandatory(true),
				r -> r.setIsWithdrawable(false), r -> r.setValidityDays(30));
		for (java.util.function.Consumer<ConsentPurposeRequest> change : changes) {
			when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
					.thenReturn(Optional.of(stored("P-TELE", 1, true)));
			ConsentPurposeRequest r = request("P-TELE", TM);
			r.setVersion(1);
			change.accept(r);

			assertEquals(2, service.updatePurpose(r).getVersion());
		}
	}

	@Test
	void onlyServiceLinesChangedKeepsTheVersionAndReplacesTheMapping() {
		ConsentPurpose current = stored("P-TELE", 1, true);
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(current));
		ConsentPurposeServiceLine tm = line("P-TELE", TM, "TM", false);
		ConsentPurposeServiceLine mmu = line("P-TELE", MMU, "MMU", false);
		ConsentPurposeServiceLine flwRemoved = line("P-TELE", FLW, "FLW", true);
		ConsentPurposeServiceLine oldRemoved = line("P-TELE", 11, "HWC", true);
		when(serviceLineRepository.findByPurposeCode("P-TELE")).thenReturn(List.of(tm, mmu, flwRemoved, oldRemoved));
		ConsentPurposeRequest r = request(" P-TELE ", TM, FLW);
		r.setVersion(1);
		r.setName(" Teleconsultation ");

		ConsentPurposeView view = service.updatePurpose(r);

		assertEquals(1, view.getVersion());
		verify(purposeRepository, never()).save(any());
		verify(purposeRepository, never()).deactivateOtherVersions(anyString(), any(), anyString());
		assertEquals(List.of(TM, FLW), view.getServiceLines().stream().map(s -> s.getServiceID()).toList());
		List<ConsentPurposeServiceLine> changed = savedLines();
		assertEquals(2, changed.size());
		assertTrue(mmu.getDeleted());
		assertEquals("editor", mmu.getModifiedBy());
		assertFalse(flwRemoved.getDeleted());
		assertEquals("editor", flwRemoved.getModifiedBy());
		assertTrue(oldRemoved.getDeleted());
	}

	@Test
	void aRenamedServiceLineIsUpdatedOnItsRow() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(stored("P-TELE", 1, true)));
		ConsentPurposeServiceLine tm = line("P-TELE", TM, "Telemedicine", false);
		when(serviceLineRepository.findByPurposeCode("P-TELE")).thenReturn(List.of(tm));
		ConsentPurposeRequest r = request("P-TELE", TM, MMU);
		r.setVersion(1);

		service.updatePurpose(r);

		assertEquals("TM", tm.getServiceLine());
		List<ConsentPurposeServiceLine> changed = savedLines();
		assertEquals(2, changed.size());
		assertEquals(MMU, changed.get(1).getServiceId());
		assertEquals("editor", changed.get(1).getCreatedBy());
	}

	@Test
	void updateRefusesAStaleVersionAnUnknownCodeAndMissingFields() {
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(stored("P-TELE", 3, true)));
		ConsentPurposeRequest stale = request("P-TELE", TM);
		stale.setVersion(2);
		assertTrue(refusal(() -> service.updatePurpose(stale)).contains("now version 3"));

		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-NONE"))
				.thenReturn(Optional.empty());
		ConsentPurposeRequest unknown = request("P-NONE", TM);
		unknown.setVersion(1);
		assertEquals("Purpose P-NONE does not exist", refusal(() -> service.updatePurpose(unknown)));

		assertTrue(refusal(() -> service.updatePurpose(null)).contains("required"));
		assertTrue(refusal(() -> service.updatePurpose(request("P-TELE", TM))).contains("version"));
		ConsentPurposeRequest noUser = request("P-TELE", TM);
		noUser.setVersion(3);
		noUser.setModifiedBy(null);
		assertTrue(refusal(() -> service.updatePurpose(noUser)).contains("modifiedBy"));
		verify(purposeRepository, never()).save(any());
	}

	// ---- get

	@Test
	void listsTheLatestVersionsMandatoryFirstWithTheirServiceLines() {
		ConsentPurpose tele = stored("P-TELE", 2, true);
		ConsentPurpose reg = stored("P-REG", 1, true);
		reg.setMandatory(true);
		ConsentPurpose fam = stored("P-FAM", 1, false);
		when(purposeRepository.findLatestVersions()).thenReturn(List.of(tele, fam, reg));
		when(serviceLineRepository.findByPurposeCodeInAndDeletedFalse(anyCollection())).thenReturn(List.of(
				line("P-TELE", TM, "TM", false), line("P-REG", MMU, "MMU", false), line("P-REG", TM, "TM", false)));

		List<ConsentPurposeView> all = service.getPurposes(null);

		assertEquals(List.of("P-REG", "P-FAM", "P-TELE"), all.stream().map(ConsentPurposeView::getPurposeCode).toList());
		assertTrue(all.get(1).getServiceLines().isEmpty());
		assertEquals(List.of("P-REG", "P-TELE"),
				service.getPurposes(TM).stream().map(ConsentPurposeView::getPurposeCode).toList());
		assertEquals(List.of("P-REG"),
				service.getPurposes(MMU).stream().map(ConsentPurposeView::getPurposeCode).toList());
	}

	@Test
	void noPurposesGivesAnEmptyList() {
		when(purposeRepository.findLatestVersions()).thenReturn(List.of());

		assertTrue(service.getPurposes(null).isEmpty());
		verify(serviceLineRepository, never()).findByPurposeCodeInAndDeletedFalse(anyList());
	}

	// ---- activate / deactivate

	@Test
	void deactivatesTheLatestVersionAndKeepsTheOthersOff() {
		ConsentPurpose current = stored("P-TELE", 2, true);
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(current));
		when(serviceLineRepository.findByPurposeCodeInAndDeletedFalse(List.of("P-TELE")))
				.thenReturn(List.of(line("P-TELE", TM, "TM", false)));

		ConsentPurposeView view = service.setActive(" P-TELE ", false, "editor");

		assertFalse(view.getIsActive());
		assertEquals("editor", current.getModifiedBy());
		assertEquals(1, view.getServiceLines().size());
		verify(purposeRepository).save(current);
		verify(purposeRepository).deactivateOtherVersions("P-TELE", 2, "editor");
	}

	@Test
	void activatingAnActivePurposeChangesNothingButStillKeepsOneActiveVersion() {
		ConsentPurpose current = stored("P-TELE", 2, true);
		when(purposeRepository.findFirstByPurposeCodeAndDeletedFalseOrderByVersionDesc("P-TELE"))
				.thenReturn(Optional.of(current));

		ConsentPurposeView view = service.setActive("P-TELE", true, "editor");

		assertTrue(view.getIsActive());
		verify(purposeRepository, never()).save(any());
		verify(purposeRepository).deactivateOtherVersions("P-TELE", 2, "editor");
	}

	@Test
	void setActiveRefusesMissingValues() {
		assertTrue(refusal(() -> service.setActive("P-TELE", null, "editor")).contains("active"));
		assertTrue(refusal(() -> service.setActive("P-TELE", true, null)).contains("modifiedBy"));
		assertTrue(refusal(() -> service.setActive(null, true, "editor")).contains("purposeCode"));
	}
}
