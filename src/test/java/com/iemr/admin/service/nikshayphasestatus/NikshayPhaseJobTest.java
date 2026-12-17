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
package com.iemr.admin.service.nikshayphasestatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import com.iemr.admin.data.nikshay.NikshayJobHistoryLog;
import com.iemr.admin.data.nikshayphasestatus.NikshayBeneficiaryType;
import com.iemr.admin.data.nikshayphasestatus.NikshayPhase;
import com.iemr.admin.data.nikshayphasestatus.NikshayPhaseCandidate;
import com.iemr.admin.service.nikshayidgenerate.NikshayIdGenerateService;
import com.iemr.admin.service.nikshayjoblog.NikshayJobHistoryLogService;
import com.iemr.admin.service.nikshayjoblog.NikshayJobRunContext;
import com.iemr.admin.service.nikshayjoblog.NikshayLogStatus;
import com.iemr.admin.service.nikshayjoblog.NikshayTriggerType;
import com.iemr.admin.service.nikshaytransferout.NikshayTransferOutService;
import com.iemr.admin.service.nikshayupload.NikshayUploadService;

/**
 * One automatic run uploads at most 200 pending chest X-rays and leaves the rest for the
 * next run. A page that fails is not repeated inside that run. The screen retry of one
 * X-ray still writes the phase status and the history log, and is not part of the cap.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NikshayPhaseJobTest {

	private static final int BACKLOG = 530;
	private static final int RUN_CAP = 200;

	private NikshayPhaseStatusService phaseStatusService;
	private NikshayPhaseRunService phaseRunService;
	private NikshayPhaseJob job;

	@BeforeEach
	void setUp() {
		phaseStatusService = mock(NikshayPhaseStatusService.class);
		phaseRunService = mock(NikshayPhaseRunService.class);
		job = new NikshayPhaseJob();
		ReflectionTestUtils.setField(job, "phaseStatusService", phaseStatusService);
		ReflectionTestUtils.setField(job, "phaseRunService", phaseRunService);
		when(phaseRunService.runInJob(any(), anyInt(), nullable(String.class), any()))
				.thenAnswer(invocation -> metrics(invocation.getArgument(0)));
		when(phaseRunService.saveSummary(any(), any())).thenReturn(null);
		when(phaseStatusService.findWaiting(any(), anyInt())).thenReturn(List.of());
		when(phaseStatusService.findEnrolledNotTransferred(anyLong(), anyInt())).thenReturn(List.of());
	}

	@Test
	void uploadsOneCapOfPendingXraysAndLeavesTheRest() {
		List<NikshayPhaseCandidate> people = people(BACKLOG, "PENDING");
		Set<Long> stillWaiting = new LinkedHashSet<>();
		for (NikshayPhaseCandidate person : people) {
			stillWaiting.add(person.getBenRegId());
		}
		when(phaseStatusService.findEnrolledNotTransferred(anyLong(), anyInt())).thenAnswer(invocation -> {
			long before = invocation.getArgument(0);
			int limit = invocation.getArgument(1);
			List<NikshayPhaseCandidate> page = new ArrayList<>();
			for (NikshayPhaseCandidate person : people) {
				if (person.getBenRegId() < before) {
					page.add(person);
					if (page.size() == limit) {
						break;
					}
				}
			}
			return page;
		});
		when(phaseStatusService.findRows(any(), anyList())).thenAnswer(invocation -> {
			List<Long> ids = invocation.getArgument(1);
			List<NikshayPhaseCandidate> rows = new ArrayList<>();
			for (Long id : ids) {
				rows.add(new NikshayPhaseCandidate(id, id, NikshayBeneficiaryType.ALL_NEGATIVE, null, "PENDING"));
			}
			return rows;
		});
		Set<Long> uploaded = new HashSet<>();
		stubXrayRun(stillWaiting, true, uploaded, null);

		job.runAllPhases(context());

		assertEquals(RUN_CAP, uploaded.size());
		assertTrue(uploaded.contains((long) BACKLOG));
		assertTrue(uploaded.contains((long) BACKLOG - RUN_CAP + 1));
		assertTrue(!uploaded.contains((long) BACKLOG - RUN_CAP));
	}

	@Test
	void keepsGoingWhenTheFirstXrayPageFailsAndTriesPendingXraysAgainNextRun() {
		Set<Long> stillWaiting = new LinkedHashSet<>();
		for (long id = 1; id <= BACKLOG; id++) {
			stillWaiting.add(id);
		}
		when(phaseStatusService.findRows(any(), anyList())).thenAnswer(invocation -> {
			List<Long> ids = invocation.getArgument(1);
			List<NikshayPhaseCandidate> rows = new ArrayList<>();
			for (Long id : ids) {
				rows.add(new NikshayPhaseCandidate(id, id, NikshayBeneficiaryType.ALL_NEGATIVE, null, "DONE"));
			}
			return rows;
		});
		Map<Long, Integer> attempts = new HashMap<>();
		stubXrayRun(stillWaiting, false, null, attempts);

		job.runAllPhases(context());

		assertEquals(RUN_CAP, attempts.size());
		for (int count : attempts.values()) {
			assertEquals(1, count);
		}

		attempts.clear();
		job.runAllPhases(context());

		assertEquals(RUN_CAP, attempts.size());
		assertTrue(attempts.containsKey(RUN_CAP + 1L));
		assertTrue(!attempts.containsKey(1L));
	}

	@Test
	void screenRetryWritesTheXrayStatusAndTheHistoryLog() {
		NikshayUploadService uploadService = mock(NikshayUploadService.class);
		NikshayJobHistoryLogService logService = mock(NikshayJobHistoryLogService.class);
		NikshayPhaseRunService runService = new NikshayPhaseRunService();
		ReflectionTestUtils.setField(runService, "batchSize", 50);
		ReflectionTestUtils.setField(runService, "uploadService", uploadService);
		ReflectionTestUtils.setField(runService, "phaseStatusService", phaseStatusService);
		ReflectionTestUtils.setField(runService, "logService", logService);
		ReflectionTestUtils.setField(runService, "idGenerateService", mock(NikshayIdGenerateService.class));
		ReflectionTestUtils.setField(runService, "transferOutService", mock(NikshayTransferOutService.class));
		when(phaseStatusService.reprocess(any(), anyList())).thenReturn(1);
		when(phaseStatusService.findRows(any(), anyList())).thenAnswer(invocation -> {
			List<Long> ids = invocation.getArgument(1);
			return List.of(new NikshayPhaseCandidate(ids.get(0), ids.get(0), NikshayBeneficiaryType.ALL_NEGATIVE,
					null, "DONE"));
		});
		when(logService.success(any(), any(), nullable(Long.class), nullable(String.class), nullable(String.class),
				nullable(String.class))).thenReturn(new NikshayJobHistoryLog());
		doAnswer(invocation -> {
			NikshayPhaseRun run = invocation.getArgument(4);
			List<Long> ids = invocation.getArgument(1);
			run.getPickedBenRegIds().addAll(ids);
			NikshayJobHistoryLog entry = new NikshayJobHistoryLog();
			entry.setBenId(ids.get(0));
			entry.setPhase(com.iemr.admin.service.nikshayjoblog.NikshayPhase.XRAY);
			entry.setStatus(NikshayLogStatus.SUCCESS);
			entry.setReferenceId("ORD-1");
			run.getLogEntries().add(entry);
			phaseStatusService.markDone(ids.get(0), NikshayBeneficiaryType.ALL_NEGATIVE, null, NikshayPhase.XRAY_UPLOAD,
					"nikshay-id", "episode-id", "1 chest X-ray result in Ni-kshay");
			return null;
		}).when(uploadService).runPhase(any(NikshayPhase.class), anyList(), anyInt(), nullable(String.class),
				any(NikshayPhaseRun.class));

		runService.reprocess(NikshayPhase.XRAY_UPLOAD, List.of(42L), true, context());

		verify(phaseStatusService).markDone(42L, NikshayBeneficiaryType.ALL_NEGATIVE, null, NikshayPhase.XRAY_UPLOAD,
				"nikshay-id", "episode-id", "1 chest X-ray result in Ni-kshay");
		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<NikshayJobHistoryLog>> saved = ArgumentCaptor.forClass(List.class);
		verify(logService, org.mockito.Mockito.atLeastOnce()).saveAll(saved.capture());
		boolean historyWritten = false;
		for (List<NikshayJobHistoryLog> batch : saved.getAllValues()) {
			for (NikshayJobHistoryLog entry : batch) {
				if (entry != null && entry.getBenId() != null && entry.getBenId() == 42L
						&& entry.getStatus() == NikshayLogStatus.SUCCESS && "ORD-1".equals(entry.getReferenceId())) {
					historyWritten = true;
				}
			}
		}
		assertTrue(historyWritten);
	}

	private void stubXrayRun(Set<Long> stillWaiting, boolean removeOnUpload, Set<Long> uploaded,
			Map<Long, Integer> attempts) {
		when(phaseStatusService.findWaiting(any(), anyInt(), nullable(String.class))).thenAnswer(invocation -> {
			NikshayPhase phase = invocation.getArgument(0);
			String beneficiaryType = invocation.getArgument(2);
			int limit = invocation.getArgument(1);
			if (phase != NikshayPhase.XRAY_UPLOAD || beneficiaryType != null) {
				return List.of();
			}
			List<NikshayPhaseCandidate> page = new ArrayList<>();
			for (Long id : stillWaiting) {
				page.add(new NikshayPhaseCandidate(id, id, NikshayBeneficiaryType.ALL_NEGATIVE, null, "PENDING"));
				if (page.size() == limit) {
					break;
				}
			}
			return page;
		});
		when(phaseRunService.runInJob(any(), anyList(), any())).thenAnswer(invocation -> {
			NikshayPhase phase = invocation.getArgument(0);
			List<Long> ids = invocation.getArgument(1);
			if (phase == NikshayPhase.XRAY_UPLOAD && ids != null) {
				List<Long> finished = new ArrayList<>(ids);
				if (uploaded != null) {
					uploaded.addAll(finished);
				}
				if (attempts != null) {
					for (Long id : finished) {
						attempts.merge(id, 1, Integer::sum);
					}
				}
				if (removeOnUpload) {
					stillWaiting.removeAll(finished);
				} else {
					stillWaiting.removeAll(finished);
					stillWaiting.addAll(finished);
				}
			}
			NikshayPhaseMetrics metrics = metrics(phase);
			metrics.setPicked(ids == null ? 0 : ids.size());
			metrics.setSucceeded(removeOnUpload && ids != null ? ids.size() : 0);
			return metrics;
		});
	}

	private static List<NikshayPhaseCandidate> people(int count, String status) {
		List<NikshayPhaseCandidate> people = new ArrayList<>();
		for (long id = count; id >= 1; id--) {
			people.add(new NikshayPhaseCandidate(id, id, NikshayBeneficiaryType.ALL_NEGATIVE, null, status));
		}
		return people;
	}

	private static NikshayPhaseMetrics metrics(NikshayPhase phase) {
		return new NikshayPhaseMetrics(phase.name());
	}

	private static NikshayJobRunContext context() {
		return new NikshayJobRunContext(NikshayTriggerType.JOB, "test");
	}
}
