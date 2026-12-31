package com.iemr.admin.controller.consentpurpose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iemr.admin.data.consentpurpose.ConsentPurposeRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationRequest;
import com.iemr.admin.data.consentpurpose.ConsentPurposeTranslationView;
import com.iemr.admin.data.consentpurpose.ConsentPurposeView;
import com.iemr.admin.data.consentpurpose.ConsentPurposeView.ServiceLineView;
import com.iemr.admin.service.consentpurpose.ConsentPurposeException;
import com.iemr.admin.service.consentpurpose.ConsentPurposeService;
import com.iemr.admin.service.consentpurpose.ConsentPurposeTranslationService;

/** Unit tests for {@link ConsentPurposeController}: JSON in and out, and how refusals are reported. */
class ConsentPurposeControllerTest {

	private ConsentPurposeService service;

	private ConsentPurposeTranslationService translationService;

	private ConsentPurposeController controller;

	private final ConsentPurposeView tele = new ConsentPurposeView("P-TELE", 1, "Teleconsultation", null, null, false,
			true, 365, true, List.of(new ServiceLineView(4, "TM")), "admin", null, null, null);

	@BeforeEach
	void setUp() {
		service = mock(ConsentPurposeService.class);
		translationService = mock(ConsentPurposeTranslationService.class);
		controller = new ConsentPurposeController(service, translationService);
	}

	private static JsonObject json(String response) {
		return JsonParser.parseString(response).getAsJsonObject();
	}

	@Test
	@SuppressWarnings("unchecked")
	void savePurposesPassesTheListAndReturnsTheSavedPurposes() {
		when(service.savePurposes(anyList())).thenReturn(List.of(tele));

		JsonObject out = json(controller.savePurposes(
				"[{\"purposeCode\":\"P-TELE\",\"name\":\"Teleconsultation\",\"isMandatory\":false,"
						+ "\"isWithdrawable\":true,\"serviceIDs\":[4],\"createdBy\":\"admin\"}]"));

		assertEquals(200, out.get("statusCode").getAsInt());
		assertTrue(out.get("data").toString().contains("P-TELE"));
		ArgumentCaptor<List<ConsentPurposeRequest>> captor = ArgumentCaptor.forClass(List.class);
		verify(service).savePurposes(captor.capture());
		assertEquals(List.of(4), captor.getValue().get(0).getServiceIDs());
	}

	@Test
	void savePurposesWithAnEmptyBodyIsPassedOnAsNull() {
		when(service.savePurposes(null)).thenThrow(new ConsentPurposeException("At least one purpose is required"));

		JsonObject out = json(controller.savePurposes(""));

		assertEquals(5000, out.get("statusCode").getAsInt());
		assertEquals("At least one purpose is required", out.get("errorMessage").getAsString());
	}

	@Test
	void updatePurposeReturnsTheLatestPurpose() {
		when(service.updatePurpose(any())).thenReturn(tele);

		JsonObject out = json(controller.updatePurpose("{\"purposeCode\":\"P-TELE\",\"version\":1}"));

		assertEquals(200, out.get("statusCode").getAsInt());
		ArgumentCaptor<ConsentPurposeRequest> captor = ArgumentCaptor.forClass(ConsentPurposeRequest.class);
		verify(service).updatePurpose(captor.capture());
		assertEquals(1, captor.getValue().getVersion());
	}

	@Test
	void aRefusalIsStatus5000WithItsReason() {
		when(service.updatePurpose(any())).thenThrow(new ConsentPurposeException("Purpose P-TELE does not exist"));

		JsonObject out = json(controller.updatePurpose("{\"purposeCode\":\"P-TELE\"}"));

		assertEquals(5000, out.get("statusCode").getAsInt());
		assertEquals("Purpose P-TELE does not exist", out.get("errorMessage").getAsString());
	}

	@Test
	void anUnexpectedFailureIsReportedAsAnError() {
		JsonObject out = json(controller.updatePurpose("{not json"));

		assertTrue(out.get("statusCode").getAsInt() >= 5000);
	}

	@Test
	void getPurposesFiltersByServiceLineWhenGiven() {
		when(service.getPurposes(4)).thenReturn(List.of(tele));
		when(service.getPurposes(null)).thenReturn(List.of());

		assertTrue(json(controller.getPurposes("{\"serviceID\":4}")).get("data").toString().contains("P-TELE"));
		assertEquals(200, json(controller.getPurposes(null)).get("statusCode").getAsInt());
		assertEquals(200, json(controller.getPurposes("")).get("statusCode").getAsInt());
		verify(service, org.mockito.Mockito.times(2)).getPurposes(null);
	}

	@Test
	void getPurposesReportsFailures() {
		when(service.getPurposes(null)).thenThrow(new IllegalStateException("db down"));

		assertTrue(json(controller.getPurposes("{}")).get("statusCode").getAsInt() >= 5000);
	}

	@Test
	void activatePurposePassesTheValues() {
		when(service.setActive("P-TELE", false, "editor")).thenReturn(tele);

		JsonObject out = json(controller
				.activatePurpose("{\"purposeCode\":\"P-TELE\",\"active\":false,\"modifiedBy\":\"editor\"}"));

		assertEquals(200, out.get("statusCode").getAsInt());
		verify(service).setActive("P-TELE", false, "editor");
	}

	@Test
	void activatePurposeWithAnEmptyBodyIsRefused() {
		JsonObject out = json(controller.activatePurpose(""));

		assertEquals(5000, out.get("statusCode").getAsInt());
		assertTrue(out.get("errorMessage").getAsString().contains("purposeCode"));
	}

	@Test
	void getTranslationsPassesTheCode() {
		when(translationService.getTranslations("P-TELE"))
				.thenReturn(List.of(new ConsentPurposeTranslationView("hi", "Tele", null)));
		when(translationService.getTranslations(null)).thenThrow(new ConsentPurposeException("purposeCode is required"));

		JsonObject out = json(controller.getTranslations("{\"purposeCode\":\"P-TELE\"}"));

		assertEquals(200, out.get("statusCode").getAsInt());
		assertTrue(out.get("data").toString().contains("Tele"));
		assertEquals(5000, json(controller.getTranslations(null)).get("statusCode").getAsInt());
		assertEquals(5000, json(controller.getTranslations("")).get("statusCode").getAsInt());
	}

	@Test
	void saveTranslationsPassesTheBody() {
		when(translationService.saveTranslations(any()))
				.thenReturn(List.of(new ConsentPurposeTranslationView("hi", "Tele", null)));

		JsonObject out = json(controller.saveTranslations("{\"purposeCode\":\"P-TELE\",\"createdBy\":\"admin\","
				+ "\"translations\":[{\"languageCode\":\"hi\",\"name\":\"Tele\"}]}"));

		assertEquals(200, out.get("statusCode").getAsInt());
		ArgumentCaptor<ConsentPurposeTranslationRequest> captor = ArgumentCaptor
				.forClass(ConsentPurposeTranslationRequest.class);
		verify(translationService).saveTranslations(captor.capture());
		assertEquals("hi", captor.getValue().getTranslations().get(0).getLanguageCode());
	}

	@Test
	void saveTranslationsReportsRefusalsAndFailures() {
		when(translationService.saveTranslations(null)).thenThrow(new ConsentPurposeException("required"));

		assertEquals(5000, json(controller.saveTranslations(null)).get("statusCode").getAsInt());
		assertTrue(json(controller.saveTranslations("{bad")).get("statusCode").getAsInt() >= 5000);
	}
}
