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
package com.iemr.admin.controller.consentnotice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iemr.admin.data.consentnotice.ConsentLanguageView;
import com.iemr.admin.data.consentnotice.ConsentNoticeAudioRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeLanguageRequest;
import com.iemr.admin.data.consentnotice.ConsentNoticeRequest;
import com.iemr.admin.data.consentnotice.NoticeAudioView;
import com.iemr.admin.data.consentnotice.NoticeMessageView;
import com.iemr.admin.data.consentnotice.NoticeMessagesView;
import com.iemr.admin.service.consentnotice.ConsentNoticeAudioService;
import com.iemr.admin.service.consentnotice.ConsentNoticeException;
import com.iemr.admin.service.consentnotice.ConsentNoticeLanguageService;
import com.iemr.admin.service.consentnotice.ConsentNoticeService;

/** Unit tests for {@link ConsentNoticeController}: JSON and multipart in, JSON out, and how refusals are reported. */
class ConsentNoticeControllerTest {

	private ConsentNoticeService noticeService;

	private ConsentNoticeAudioService audioService;

	private ConsentNoticeLanguageService languageService;

	private ConsentNoticeController controller;

	@BeforeEach
	void setUp() {
		noticeService = mock(ConsentNoticeService.class);
		audioService = mock(ConsentNoticeAudioService.class);
		languageService = mock(ConsentNoticeLanguageService.class);
		controller = new ConsentNoticeController(noticeService, audioService, languageService);
	}

	private static JsonObject json(String response) {
		return JsonParser.parseString(response).getAsJsonObject();
	}

	@Test
	void getLanguagesReturnsTheMaster() {
		when(noticeService.getLanguages()).thenReturn(
				List.of(new ConsentLanguageView("ur", "Urdu", "اردو", "Perso-Arabic", "RTL", false, 23)));

		JsonObject out = json(controller.getLanguages(null));

		assertEquals(200, out.get("statusCode").getAsInt());
		assertTrue(out.get("data").toString().contains("RTL"));
	}

	@Test
	void getMessagesPassesProjectAndContext() {
		when(noticeService.getMessages(any())).thenReturn(new NoticeMessagesView(3, "REGISTRATION",
				new NoticeMessagesView.VersionView(11L, 2), null, List.of()));

		JsonObject out = json(controller.getMessages("{\"projectId\":3,\"context\":\"REGISTRATION\"}"));

		assertEquals(200, out.get("statusCode").getAsInt());
		assertTrue(out.get("data").toString().contains("\"noticeVersionId\":\"11\""));
		ArgumentCaptor<ConsentNoticeRequest> captor = ArgumentCaptor.forClass(ConsentNoticeRequest.class);
		verify(noticeService).getMessages(captor.capture());
		assertEquals(3, captor.getValue().getProjectId());
	}

	@Test
	void getMessageAndSaveMessagePassTheBody() {
		NoticeMessageView view = new NoticeMessageView();
		view.setLanguageCode("hi");
		when(noticeService.getMessage(any())).thenReturn(view);
		when(noticeService.saveMessage(any())).thenReturn(view);

		assertEquals(200, json(controller.getMessage("{\"languageCode\":\"hi\",\"version\":\"DRAFT\"}"))
				.get("statusCode").getAsInt());
		assertEquals(200, json(controller.saveMessage("{\"languageCode\":\"hi\",\"body\":\"x\"}")).get("statusCode")
				.getAsInt());
		ArgumentCaptor<ConsentNoticeRequest> captor = ArgumentCaptor.forClass(ConsentNoticeRequest.class);
		verify(noticeService).saveMessage(captor.capture());
		assertEquals("x", captor.getValue().getBody());
	}

	@Test
	void aRefusalIsStatus5000WithItsReason() {
		when(noticeService.saveMessage(null)).thenThrow(new ConsentNoticeException("Save the English message first"));

		JsonObject out = json(controller.saveMessage(null));

		assertEquals(5000, out.get("statusCode").getAsInt());
		assertEquals("Save the English message first", out.get("errorMessage").getAsString());
	}

	@Test
	void anUnexpectedFailureIsReportedAsAnError() {
		assertTrue(json(controller.getMessages("{not json")).get("statusCode").getAsInt() >= 5000);
	}

	@Test
	void uploadAudioPassesTheFormFields() {
		MockMultipartFile file = new MockMultipartFile("file", "a.mp3", "audio/mpeg", new byte[] { 1 });
		when(audioService.uploadAudio(any())).thenReturn(new NoticeAudioView("hi", "MESSAGE", "11/hi.mp3", "ab"));

		JsonObject out = json(controller.uploadAudio(3, "REGISTRATION", "hi", "MESSAGE", "ab", "admin", file));

		assertEquals(200, out.get("statusCode").getAsInt());
		assertTrue(out.get("data").toString().contains("11/hi.mp3"));
		ArgumentCaptor<ConsentNoticeAudioRequest> captor = ArgumentCaptor.forClass(ConsentNoticeAudioRequest.class);
		verify(audioService).uploadAudio(captor.capture());
		ConsentNoticeAudioRequest r = captor.getValue();
		assertEquals(3, r.getProjectId());
		assertEquals("REGISTRATION", r.getContext());
		assertEquals("hi", r.getLanguageCode());
		assertEquals("MESSAGE", r.getAudioType());
		assertEquals("ab", r.getSha256());
		assertEquals("admin", r.getCreatedBy());
		assertSame(file, r.getFile());
	}

	@Test
	void deleteAudioPassesTheBody() {
		when(audioService.deleteAudio(any())).thenReturn(new NoticeAudioView("hi", "GUARDIAN", null, null));

		JsonObject out = json(controller.deleteAudio("{\"audioType\":\"GUARDIAN\"}"));

		assertEquals(200, out.get("statusCode").getAsInt());
		ArgumentCaptor<ConsentNoticeRequest> captor = ArgumentCaptor.forClass(ConsentNoticeRequest.class);
		verify(audioService).deleteAudio(captor.capture());
		assertEquals("GUARDIAN", captor.getValue().getAudioType());
		assertNull(captor.getValue().getLanguageCode());
	}

	@Test
	void saveLanguagePassesTheMessageFilesAndRemovals() {
		MockMultipartFile message = new MockMultipartFile("messageAudio", "m.mp3", "audio/mpeg", new byte[] { 1 });
		MockMultipartFile declaration = new MockMultipartFile("declarationAudio", "d.mp3", "audio/mpeg",
				new byte[] { 2 });
		MockMultipartFile guardian = new MockMultipartFile("guardianAudio", "g.mp3", "audio/mpeg", new byte[] { 3 });
		NoticeMessageView view = new NoticeMessageView();
		view.setAudioRef("11/hi-message-abc.mp3");
		when(languageService.saveLanguage(any())).thenReturn(view);

		JsonObject out = json(controller.saveLanguage("{\"projectId\":3,\"languageCode\":\"hi\",\"body\":\"b\"}",
				message, "s1", declaration, "s2", guardian, "s3", "GUARDIAN"));

		assertEquals(200, out.get("statusCode").getAsInt());
		assertTrue(out.get("data").toString().contains("11/hi-message-abc.mp3"));
		ArgumentCaptor<ConsentNoticeLanguageRequest> captor = ArgumentCaptor
				.forClass(ConsentNoticeLanguageRequest.class);
		verify(languageService).saveLanguage(captor.capture());
		ConsentNoticeLanguageRequest r = captor.getValue();
		assertEquals("b", r.getMessage().getBody());
		assertSame(message, r.getMessageAudio());
		assertEquals("s1", r.getMessageAudioSha256());
		assertSame(declaration, r.getDeclarationAudio());
		assertEquals("s2", r.getDeclarationAudioSha256());
		assertSame(guardian, r.getGuardianAudio());
		assertEquals("s3", r.getGuardianAudioSha256());
		assertEquals("GUARDIAN", r.getRemoveAudio());
	}

	@Test
	void saveLanguageWithoutAMessageIsRefused() {
		when(languageService.saveLanguage(any())).thenThrow(new ConsentNoticeException("message is required"));

		JsonObject out = json(controller.saveLanguage(null, null, null, null, null, null, null, null));

		assertEquals(5000, out.get("statusCode").getAsInt());
		assertEquals("message is required", out.get("errorMessage").getAsString());
	}
}
