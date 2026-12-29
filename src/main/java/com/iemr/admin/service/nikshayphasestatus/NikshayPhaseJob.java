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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.iemr.admin.data.nikshay.NikshayJobHistoryLog;
import com.iemr.admin.data.nikshayphasestatus.NikshayPhase;
import com.iemr.admin.data.nikshayphasestatus.NikshayPhaseCandidate;
import com.iemr.admin.service.nikshayjoblog.NikshayJobRunContext;
import com.iemr.admin.service.nikshayjoblog.NikshayTriggerType;

/**
 * The one automatic Ni-kshay job (BRD FR-19, section 11.2). NikshayJobSchedulingConfig
 * fires it with the cron in nikshay.job.cron (one cron for every phase), and
 * POST /nikshay/phase/job/run starts it by hand and returns once the run is accepted.
 * Only one whole run goes at a time. One run enrols at most 200 new people. Chest X-ray,
 * sputum, contacts, and transfer then each take at most 200 pending records that are
 * ready to send. A pending row with no completed result stays pending and does not use
 * that cap. The rest stay for the next run. A screen retry of one X-ray or sputum still
 * runs that phase for the chosen person and is not part of this cap. One JOB summary
 * row is written to nikshay_worker_job_history_log, with the picked, succeeded, failed, not
 * applicable and waiting counts of the run and of each pass as JSON in its message.
 */
@Component
public class NikshayPhaseJob {
	private static final Logger logger = LoggerFactory.getLogger(NikshayPhaseJob.class);

	// Shown as triggered_by in the job history log
	static final String TRIGGERED_BY = "nikshay-job";

	// New people enrolled in one run, and ready pending records taken in each phase.
	// Anything past this stays pending for the next run.
	private static final int RUN_CAP = 200;

	@Autowired
	private NikshayPhaseStatusService phaseStatusService;

	@Autowired
	private NikshayPhaseRunService phaseRunService;

	// True while a whole job run (cron or POST /nikshay/phase/job/run) is going
	private boolean jobRunning;

	// Manual triggers return before the phases finish, so the work runs here.
	private final ExecutorService jobRunner = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "nikshay-job-manual");
		thread.setDaemon(true);
		return thread;
	});

	/** The cron's entry point. A cron that fires while a whole run is still going is skipped. */
	public void runAutomaticPhases() {
		try {
			runAllPhases(new NikshayJobRunContext(NikshayTriggerType.JOB, TRIGGERED_BY));
		} catch (IllegalStateException e) {
			logger.info("Ni-kshay job not started: {}", e.getMessage());
		}
	}

	/**
	 * Accepts a manual run and returns. The phases continue on a background thread.
	 * Throws IllegalStateException when a whole run is already going.
	 */
	public void trigger(NikshayJobRunContext context) {
		claimRun();
		try {
			jobRunner.execute(() -> finishRun(context));
		} catch (RuntimeException e) {
			releaseRun();
			throw e;
		}
	}

	/**
	 * Runs enrolment for up to 200 new people, then up to 200 ready pending records in each
	 * of chest X-ray, sputum, contacts, and transfer. Returns the JOB summary row. Used by
	 * the cron. Throws IllegalStateException when a whole run is already going.
	 */
	public NikshayJobHistoryLog runAllPhases(NikshayJobRunContext context) {
		claimRun();
		try {
			return runPhases(context);
		} finally {
			releaseRun();
		}
	}

	private void claimRun() {
		synchronized (this) {
			if (jobRunning) {
				throw new IllegalStateException("The Ni-kshay job is already running");
			}
			jobRunning = true;
		}
	}

	private void releaseRun() {
		synchronized (this) {
			jobRunning = false;
		}
	}

	private void finishRun(NikshayJobRunContext context) {
		try {
			runPhases(context);
		} catch (Exception e) {
			logger.error("Ni-kshay job {} could not finish", context.getJobRunId(), e);
		} finally {
			releaseRun();
		}
	}

	private NikshayJobHistoryLog runPhases(NikshayJobRunContext context) {
		logger.info("Ni-kshay job {} started by {}", context.getJobRunId(), context.getTriggeredBy());
		NikshayJobRunSummary summary = new NikshayJobRunSummary();
		long jobStarted = System.currentTimeMillis();
		record(summary, NikshayPhase.ENROLMENT, 1, runWaiting(NikshayPhase.ENROLMENT, RUN_CAP, context));
		// Ready pending rows only. Enrolled people who are still waiting for a result are not
		// picked here, so they cannot use up the cap before a completed chest X-ray or sputum.
		drainUploads(NikshayPhase.XRAY_UPLOAD, 1, null, context, summary);
		drainUploads(NikshayPhase.NAAT_UPLOAD, 1, null, context, summary);
		drainUploads(NikshayPhase.CONTACTS, 1, null, context, summary);
		drainUploads(NikshayPhase.XRAY_UPLOAD, 2, "CONTACT", context, summary);
		drainUploads(NikshayPhase.NAAT_UPLOAD, 2, "CONTACT", context, summary);
		drainTransfers(context, summary);
		summary.finish();
		logger.info("Ni-kshay job {} finished in {} ms: picked {}, succeeded {}, failed {}, not applicable {}, waiting {}",
				context.getJobRunId(), System.currentTimeMillis() - jobStarted, summary.getPicked(),
				summary.getSucceeded(), summary.getFailed(), summary.getNotApplicable(), summary.getWaiting());
		return phaseRunService.saveSummary(context, summary);
	}

	// Up to 200 pending rows that are ready to send. A person tried here is not asked again
	// until the next run. Chest X-ray and sputum each have their own cap.
	private void drainUploads(NikshayPhase phase, int pass, String beneficiaryType, NikshayJobRunContext context,
			NikshayJobRunSummary summary) {
		List<Long> ids = new ArrayList<>();
		for (NikshayPhaseCandidate candidate : phaseStatusService.findWaiting(phase, RUN_CAP, beneficiaryType)) {
			if (!ids.contains(candidate.getBenRegId())) {
				ids.add(candidate.getBenRegId());
			}
			if (ids.size() >= RUN_CAP) {
				break;
			}
		}
		if (ids.isEmpty()) {
			return;
		}
		record(summary, phase, pass, runPeople(phase, ids, context));
		if (ids.size() >= RUN_CAP) {
			logger.info("Ni-kshay job: {} pass {} stopped at {} pending records; the next run continues", phase,
					pass, RUN_CAP);
		}
	}

	// One transfer page of at most 200. The waiting query leaves an index inside two days of
	// diagnosis with a contact still pending for a later run.
	private void drainTransfers(NikshayJobRunContext context, NikshayJobRunSummary summary) {
		NikshayPhaseMetrics metrics = runWaiting(NikshayPhase.TRANSFER_OUT, RUN_CAP, context);
		record(summary, NikshayPhase.TRANSFER_OUT, 1, metrics);
		int picked = metrics.getPicked() == null ? 0 : metrics.getPicked();
		if (picked >= RUN_CAP) {
			logger.info("Ni-kshay job: {} pass 1 stopped at {} pending records; the next run continues",
					NikshayPhase.TRANSFER_OUT, RUN_CAP);
		}
	}

	private NikshayPhaseMetrics runPeople(NikshayPhase phase, List<Long> benRegIds, NikshayJobRunContext context) {
		try {
			return phaseRunService.runInJob(phase, benRegIds, context);
		} catch (IllegalStateException e) {
			logger.info("Ni-kshay job: {} skipped: {}", phase, e.getMessage());
			return NikshayPhaseMetrics.skipped(phase.name());
		} catch (Exception e) {
			logger.error("Ni-kshay job: {} could not run", phase, e);
			return NikshayPhaseMetrics.couldNotRun(phase.name(), e);
		}
	}

	private NikshayPhaseMetrics runWaiting(NikshayPhase phase, int limit, NikshayJobRunContext context) {
		try {
			return phaseRunService.runInJob(phase, limit, null, context);
		} catch (IllegalStateException e) {
			logger.info("Ni-kshay job: {} skipped: {}", phase, e.getMessage());
			return NikshayPhaseMetrics.skipped(phase.name());
		} catch (Exception e) {
			logger.error("Ni-kshay job: {} could not run", phase, e);
			return NikshayPhaseMetrics.couldNotRun(phase.name(), e);
		}
	}

	private void record(NikshayJobRunSummary summary, NikshayPhase phase, int pass, NikshayPhaseMetrics metrics) {
		metrics.setPhase(phase.name());
		metrics.setPass(pass);
		summary.add(metrics);
		logger.info("Ni-kshay job: {} pass {} {}: picked {}, succeeded {}, failed {}, not applicable {}, waiting {}",
				phase, pass, metrics.getResult(), metrics.getPicked(), metrics.getSucceeded(), metrics.getFailed(),
				metrics.getNotApplicable(), metrics.getWaiting());
	}

}
