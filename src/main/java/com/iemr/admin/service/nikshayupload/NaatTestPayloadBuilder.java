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
package com.iemr.admin.service.nikshayupload;

import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * TrueNat (MTB) payload for Ni-kshay's AddDiagnosticsTest: type "Truenat (MTB)".
 * FinalInterpretation is one of the five values on the Ni-kshay form: M.Tb. detected,
 * M.Tb. not detected, Error, Invalid, DNA extraction error.
 */
@Component
public class NaatTestPayloadBuilder extends DiagnosticsTestPayloadBuilder {

	// Exact option values from the Ni-kshay MTB Final Interpretation list
	static final String DETECTED = "M.Tb. detected";
	static final String NOT_DETECTED = "M.Tb. not detected";
	static final String ERROR = "Error";
	static final String INVALID = "Invalid";
	static final String DNA_EXTRACTION_ERROR = "DNA extraction error";

	// Keys are the normalized AMRIT result text (lower case, hyphens as spaces)
	private static final Map<String, String> INTERPRETATIONS = new HashMap<>();
	static {
		INTERPRETATIONS.put("tb positive", DETECTED);
		INTERPRETATIONS.put("mtb detected", DETECTED);
		INTERPRETATIONS.put("m.tb detected", DETECTED);
		INTERPRETATIONS.put("m.tb. detected", DETECTED);
		// TB is present. Rif resistance is a separate MTB-RIF order.
		INTERPRETATIONS.put("dr tb", DETECTED);
		INTERPRETATIONS.put("non dr tb", DETECTED);
		INTERPRETATIONS.put("tb negative", NOT_DETECTED);
		INTERPRETATIONS.put("mtb not detected", NOT_DETECTED);
		INTERPRETATIONS.put("m.tb not detected", NOT_DETECTED);
		INTERPRETATIONS.put("m.tb. not detected", NOT_DETECTED);
		INTERPRETATIONS.put("error", ERROR);
		INTERPRETATIONS.put("invalid", INVALID);
		INTERPRETATIONS.put("dna extraction error", DNA_EXTRACTION_ERROR);
	}

	@Override
	public NikshayTestType getTestType() {
		return NikshayTestType.NAAT;
	}

	@Override
	protected String nikshayTestType() {
		return "Truenat (MTB)";
	}

	// TrueNat results go to Ni-kshay with reason "Diagnosis of TB" (tested on beta 2026-10-30)
	@Override
	protected String reasonForTesting() {
		return "Diagnosis of TB";
	}

	@Override
	protected Map<String, String> interpretations() {
		return INTERPRETATIONS;
	}
}
