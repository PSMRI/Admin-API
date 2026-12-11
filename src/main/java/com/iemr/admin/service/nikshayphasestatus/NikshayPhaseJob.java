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

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.iemr.admin.data.nikshay.NikshayJobHistoryLog;
import com.iemr.admin.data.nikshayphasestatus.NikshayPhase;
import com.iemr.admin.service.nikshayjoblog.NikshayJobRunContext;
import com.iemr.admin.service.nikshayjoblog.NikshayTriggerType;

/**
 * The one automatic Ni-kshay job (BRD FR-19, section 11.2). NikshayJobSchedulingConfig
 * fires it with the cron in nikshay.job.cron (one cron for every phase), and
 * POST /nikshay/phase/job/run starts it by hand and returns once the run is accepted.
 * Only one whole run goes at a time. Each run
 * goes through the phases in order. A phase that is already running (a manual push) is
 * skipped until the next run; a phase that fails does not stop the others. One JOB summary
 * row is written to nikshay_worker_job_history_log, with the picked, succeeded, failed, not
 * applicable and waiting counts of the run and of each pass as JSON in its message.
 */
@Component
public class NikshayPhaseJob {
	private static final Logger logger = LoggerFactory.getLogger(NikshayPhaseJob.class);

	// Shown as triggered_by in the job history log
	static final String TRIGGERED_BY = "nikshay-job";

	// Order of a beneficiary's flow: Ni-kshay ID, the index patient's X-ray and NAAT, contacts,
	// then the contacts' own X-ray and NAAT, then transfer out. The upload phases run again
	// after contacts so a contact enrolled in this run has their results pushed before transfer.
	static final NikshayPhase[] PHASE_ORDER = { NikshayPhase.ENROLMENT, NikshayPhase.XRAY_UPLOAD,
			NikshayPhase.NAAT_UPLOAD, NikshayPhase.CONTACTS, NikshayPhase.XRAY_UPLOAD, NikshayPhase.NAAT_UPLOAD,
			NikshayPhase.TRANSFER_OUT };

	// The batch size caps how many index patients start. The contact X-ray and sputum pass,
	// and transfer, take every one of those households whose results are already done, so
	// contacts do not stay queued behind the batch size. Far above one hour of families.
	private static final int CONTACT_FOLLOW_UP_LIMIT = 10000;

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
	 * Runs every phase in PHASE_ORDER and returns the JOB summary row. Used by the cron.
	 * Throws IllegalStateException when a whole run is already going.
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
		int uploadPass = 0;
		long jobStarted = System.currentTimeMillis();
		for (NikshayPhase phase : PHASE_ORDER) {
			// The first X-ray and TrueNat passes use the batch size. The passes after
			// contacts upload every waiting contact, and transfer sends everyone ready.
			boolean contactFollowUp;
			if (phase == NikshayPhase.XRAY_UPLOAD || phase == NikshayPhase.NAAT_UPLOAD) {
				contactFollowUp = ++uploadPass > 2;
			} else {
				contactFollowUp = phase == NikshayPhase.TRANSFER_OUT;
			}
			NikshayPhaseMetrics metrics;
			long phaseStarted = System.currentTimeMillis();
			try {
				metrics = contactFollowUp
						? phaseRunService.runInJob(phase, CONTACT_FOLLOW_UP_LIMIT,
								phase == NikshayPhase.TRANSFER_OUT ? null : "CONTACT", context)
						: phaseRunService.runInJob(phase, context);
				logger.info("Ni-kshay job: {} {} in {} ms, picked {}, succeeded {}, failed {}, not applicable {}, waiting {}",
						phase, metrics.getResult(), System.currentTimeMillis() - phaseStarted, metrics.getPicked(),
						metrics.getSucceeded(), metrics.getFailed(), metrics.getNotApplicable(), metrics.getWaiting());
			} catch (IllegalStateException e) {
				// Already running (a manual push): the next run picks it up
				logger.info("Ni-kshay job: {} skipped: {}", phase, e.getMessage());
				metrics = NikshayPhaseMetrics.skipped(phase.name());
			} catch (Exception e) {
				logger.error("Ni-kshay job: {} could not run", phase, e);
				metrics = NikshayPhaseMetrics.couldNotRun(phase.name(), e);
			}
			if (contactFollowUp && phase != NikshayPhase.TRANSFER_OUT) {
				metrics.setPass(2);
			}
			summary.add(metrics);
		}
		summary.finish();
		logger.info("Ni-kshay job {} finished in {} ms: picked {}, succeeded {}, failed {}, not applicable {}, waiting {}",
				context.getJobRunId(), System.currentTimeMillis() - jobStarted, summary.getPicked(),
				summary.getSucceeded(), summary.getFailed(), summary.getNotApplicable(), summary.getWaiting());
		return phaseRunService.saveSummary(context, summary);
	}
}
