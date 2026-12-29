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
package com.iemr.admin.repo.nikshayidgenerate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.nikshayidgenerate.NikshayDiagnosisGate;
import com.iemr.admin.data.nikshayidgenerate.NikshayEnrollResult;
import com.iemr.admin.data.nikshayidgenerate.NikshayFlowScenario;
import com.iemr.admin.data.nikshayidgenerate.NikshayHouseholdMemberDTO;
import com.iemr.admin.data.nikshayidgenerate.NikshayIdGenerateBeneficiaryDTO;
import com.iemr.admin.data.nikshayidgenerate.NikshayLinkStatus;

/**
 * Reads the people a NAAT-mapped village still has to enrol. Plain SQL through JdbcTemplate
 * (as in NikshayExportRepository) because the query joins db_identity and db_iemr on the same
 * MySQL server. The pick is several short queries: NAAT villages, a page of people whose
 * permanent address village is one of them, then who among those ids can be enrolled.
 * Positive or negative is a separate
 * read of those households only. One join across every beneficiary is not used.
 */
@Repository
public class NikshayIdGenerateRepository {

	// The primary key of the row a mapping column points at. Rows synced from the app are
	// referenced by VanSerialNo and VanID; the primary key with the same number is usually
	// another person's row. Rows created on the server are referenced by primary key: that row
	// is used only when there is no VanSerialNo match and the same user created it and the
	// mapping, so a number that merely collides (seen live) is not taken.
	private static final String DETAILS_ID_OF_M = "COALESCE("
			+ "(SELECT MAX(x.BeneficiaryDetailsId) FROM db_identity.i_beneficiarydetails x "
			+ "  WHERE x.VanSerialNo = m.BenDetailsId AND x.VanID = m.VanID), "
			+ "(SELECT y.BeneficiaryDetailsId FROM db_identity.i_beneficiarydetails y "
			+ "  WHERE y.BeneficiaryDetailsId = m.BenDetailsId AND y.CreatedBy = m.CreatedBy))";

	private static final String ADDRESS_ID_OF_M = "COALESCE("
			+ "(SELECT MAX(x.BenAddressID) FROM db_identity.i_beneficiaryaddress x "
			+ "  WHERE x.VanSerialNo = m.BenAddressID AND x.VanID = m.VanID), "
			+ "(SELECT y.BenAddressID FROM db_identity.i_beneficiaryaddress y "
			+ "  WHERE y.BenAddressID = m.BenAddressID AND y.CreatedBy = m.CreatedBy))";

	private static final String CONTACTS_ID_OF_M = "COALESCE("
			+ "(SELECT MAX(x.BenContactsID) FROM db_identity.i_beneficiarycontacts x "
			+ "  WHERE x.VanSerialNo = m.BenContactsId AND x.VanID = m.VanID), "
			+ "(SELECT y.BenContactsID FROM db_identity.i_beneficiarycontacts y "
			+ "  WHERE y.BenContactsID = m.BenContactsId AND y.CreatedBy = m.CreatedBy))";

	private static final String DETAILS_ID_OF_MAP = "COALESCE("
			+ "(SELECT MAX(x.BeneficiaryDetailsId) FROM db_identity.i_beneficiarydetails x "
			+ "  WHERE x.VanSerialNo = map.BenDetailsId AND x.VanID = map.VanID), "
			+ "(SELECT y.BeneficiaryDetailsId FROM db_identity.i_beneficiarydetails y "
			+ "  WHERE y.BeneficiaryDetailsId = map.BenDetailsId AND y.CreatedBy = map.CreatedBy))";

	private static final String CONTACTS_ID_OF_MAP = "COALESCE("
			+ "(SELECT MAX(x.BenContactsID) FROM db_identity.i_beneficiarycontacts x "
			+ "  WHERE x.VanSerialNo = map.BenContactsId AND x.VanID = map.VanID), "
			+ "(SELECT y.BenContactsID FROM db_identity.i_beneficiarycontacts y "
			+ "  WHERE y.BenContactsID = map.BenContactsId AND y.CreatedBy = map.CreatedBy))";

	// Columns of the eligibility query (Q1 of NIKSHAY_ENROLLMENT.sql), shared with the
	// all-negative household query and the contacts-by-id query
	private static final String BENEFICIARY_COLUMN_LIST_SQL = ""
			+ "  m.BenRegId AS beneficiary_id, "
			+ "  hh.houseoldId, "
			+ "  d.FirstName, "
			+ "  NULLIF(TRIM(CONCAT_WS(' ', d.MiddleName, d.LastName)), '') AS LastName, "
			+ "  NULLIF(TRIM(d.FatherName), '') AS FathersName, "
			+ "  TIMESTAMPDIFF(YEAR, d.DOB, CURDATE()) AS Age, "
			+ "  DATE_FORMAT(d.DOB, '%d-%m-%Y') AS DateOfBirth, "
			+ "  CASE "
			+ "    WHEN UPPER(IFNULL(d.Gender, '')) LIKE 'M%' THEN 'Male' "
			+ "    WHEN UPPER(IFNULL(d.Gender, '')) LIKE 'F%' THEN 'Female' "
			+ "    WHEN UPPER(IFNULL(d.Gender, '')) LIKE 'T%' THEN 'Transgender' "
			+ "    ELSE NULL "
			+ "  END AS Gender, "
			+ "  COALESCE(c.PreferredPhoneNum, c.PhoneNum1, c.EmergencyContactNum) AS PrimaryPhone, "
			+ "  NULLIF(TRIM(ad.PermAddrLine1), '') AS Address, "
			+ "  NULLIF(TRIM(ad.PermPinCode), '') AS Pincode, "
			+ "  COALESCE(NULLIF(TRIM(hh.residentialArea), ''), 'Unknown') AS Area, "
			+ "  COALESCE(NULLIF(TRIM(d.MaritalStatus), ''), 'Unknown') AS MaritalStatus, "
			+ "  COALESCE(NULLIF(TRIM(d.occupation), ''), 'Unknown') AS Occupation, "
			+ "  COALESCE(NULLIF(TRIM(hh.type_bpl_apl), ''), 'Unknown') AS SocioeconomicStatus, "
			+ "  CASE "
			+ "    WHEN UPPER(TRIM(IFNULL(d.community, ''))) IN ('SC', 'ST') THEN UPPER(TRIM(d.community)) "
			+ "    ELSE 'Others' "
			+ "  END AS caste, "
			+ "  'Not Applicable' AS KeyPopulation, "
			+ "  CASE "
			+ "    WHEN CONCAT_WS(',', "
			+ "      IF(LOWER(TRIM(IFNULL(scr.cough_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Cough for more than 2 weeks', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.fever_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Fever', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.weight_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Weight loss', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.sweats_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Night sweats', NULL) "
			+ "    ) = '' THEN 'Asymptomatic,' "
			+ "    ELSE CONCAT(CONCAT_WS(',', "
			+ "      IF(LOWER(TRIM(IFNULL(scr.cough_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Cough for more than 2 weeks', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.fever_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Fever', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.weight_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Weight loss', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.sweats_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Night sweats', NULL) "
			+ "    ), ',') "
			+ "  END AS Symptom, "
			+ "  CASE "
			+ "    WHEN UPPER(IFNULL(scr.hiv_status, '')) IN ('POSITIVE', 'REACTIVE', 'R') THEN 'Reactive' "
			+ "    WHEN UPPER(IFNULL(scr.hiv_status, '')) IN ('NEGATIVE', 'NON-REACTIVE', 'NON REACTIVE', 'NR') THEN 'Non-Reactive' "
			+ "    ELSE 'Unknown' "
			+ "  END AS HIVStatus, "
			// The master's ID columns are AMRIT's own numbers; Ni-kshay's IDs are in NikshayCode.
			// The village has no code: its Ni-kshay ID is looked up by name on the portal
			+ "  ad.PermVillageId AS ResidenceHierarchyId, "
			+ "  nv.NikshayVillageID  AS nikshay_village_id, "
			+ "  nv.VillageName       AS nikshay_village_name, "
			+ "  CAST(NULLIF(TRIM(ns.NikshayCode), '') AS UNSIGNED) AS nikshay_state_id, "
			+ "  CAST(NULLIF(TRIM(nd.NikshayCode), '') AS UNSIGNED) AS nikshay_district_id, "
			+ "  CAST(NULLIF(TRIM(nt.NikshayCode), '') AS UNSIGNED) AS nikshay_tu_id, "
			+ "  CAST(NULLIF(TRIM(nf.NikshayCode), '') AS UNSIGNED) AS SelectedHierarchyId ";

	// Latest screening only. Confirmed, suspected and diagnostics are not joined here:
	// positive or negative is decided by a separate query on the same page of ids.
	private static final String CLINICAL_JOINS_SQL = ""
			+ "LEFT JOIN db_iemr.tb_screening scr "
			+ "  ON scr.id = ( "
			+ "    SELECT s2.id FROM db_iemr.tb_screening s2 "
			+ "    WHERE s2.ben_reg_id = m.BenRegId AND s2.deleted = 0 "
			+ "    ORDER BY s2.id DESC LIMIT 1) ";

	// Facility, TU, district and state stay optional: a village with no hierarchy row is still
	// returned, with those ids null.
	private static final String HIERARCHY_JOINS_SQL = ""
			+ "LEFT JOIN db_iemr.m_nikshay_facility nf "
			+ "  ON nf.NikshayFacilityID = nv.NikshayFacilityID "
			+ " AND (nf.Deleted = 0 OR nf.Deleted IS NULL) "
			+ "LEFT JOIN db_iemr.m_nikshay_tu nt "
			+ "  ON nt.NikshayTUID = nf.NikshayTUID "
			+ " AND (nt.Deleted = 0 OR nt.Deleted IS NULL) "
			+ "LEFT JOIN db_iemr.m_nikshay_district nd "
			+ "  ON nd.NikshayDistrictID = nt.NikshayDistrictID "
			+ " AND (nd.Deleted = 0 OR nd.Deleted IS NULL) "
			+ "LEFT JOIN db_iemr.m_nikshay_state ns "
			+ "  ON ns.NikshayStateID = nd.NikshayStateID "
			+ " AND (ns.Deleted = 0 OR ns.Deleted IS NULL) ";

	// Contacts lookup by BenRegId. Starts at the beneficiary; the caller already chose the ids.
	private static final String BENEFICIARY_FROM_BY_ID_SQL = "FROM db_identity.i_beneficiarymapping m "
			+ "INNER JOIN db_identity.i_beneficiarydetails d "
			+ "  ON d.BeneficiaryDetailsId = " + DETAILS_ID_OF_M + " AND d.Deleted = 0 "
			+ "INNER JOIN db_identity.i_beneficiaryaddress ad "
			+ "  ON ad.BenAddressID = " + ADDRESS_ID_OF_M + " AND ad.Deleted = 0 "
			+ "LEFT JOIN db_identity.i_beneficiarycontacts c "
			+ "  ON c.BenContactsID = " + CONTACTS_ID_OF_M + " "
			+ CLINICAL_JOINS_SQL
			+ "LEFT JOIN db_identity.i_beneficiarydetails_rmnch rm "
			+ "  ON rm.beneficiaryDetails_RmnchId = ( "
			+ "    SELECT MAX(r2.beneficiaryDetails_RmnchId) "
			+ "    FROM db_identity.i_beneficiarydetails_rmnch r2 "
			+ "    WHERE r2.BeneficiaryRegID = m.BenRegId "
			+ "      AND r2.houseoldId IS NOT NULL "
			+ "      AND (r2.Deleted = 0 OR r2.Deleted IS NULL) "
			+ "  ) "
			+ "LEFT JOIN db_identity.i_householddetails hh "
			+ "  ON hh.houseHoldDetailsId = ( "
			+ "    SELECT MAX(h2.houseHoldDetailsId) "
			+ "    FROM db_identity.i_householddetails h2 "
			+ "    WHERE h2.houseoldId = rm.houseoldId "
			+ "      AND (h2.Deleted = 0 OR h2.Deleted IS NULL) "
			+ "  ) "
			+ "LEFT JOIN db_iemr.m_nikshay_village nv "
			+ "  ON nv.NikshayVillageID = ad.PermVillageId "
			+ " AND (nv.Deleted = 0 OR nv.Deleted IS NULL) "
			+ HIERARCHY_JOINS_SQL;

	private static final String BENEFICIARY_COLUMNS_SQL = "SELECT "
			+ BENEFICIARY_COLUMN_LIST_SQL
			+ BENEFICIARY_FROM_BY_ID_SQL;

	// Step 1. Villages whose NAAT login can be used. Same active-login rule as
	// NikshayDeviceCredentialRepo.findActiveCredentials. A deleted village master is left out.
	private static final String NAAT_VILLAGE_IDS_SQL = "SELECT DISTINCT map.village_id AS village_id "
			+ "FROM db_iemr.m_nikshay_device_village_mapping map "
			+ "INNER JOIN db_iemr.m_nikshay_device_configuration dev ON dev.id = map.device_detail_id "
			+ "INNER JOIN db_iemr.m_nikshay_village nv ON nv.NikshayVillageID = map.village_id "
			+ " AND (nv.Deleted = 0 OR nv.Deleted IS NULL) "
			+ "WHERE map.is_active = true AND dev.is_active = true AND dev.device_name = 'NAAT' "
			+ " AND map.village_id IS NOT NULL "
			+ " AND NULLIF(TRIM(dev.phi_user_id), '') IS NOT NULL "
			+ " AND NULLIF(TRIM(dev.password), '') IS NOT NULL "
			+ "ORDER BY map.village_id DESC";

	// Step 2. People whose permanent address village is one of these Ni-kshay villages, one page,
	// highest BenRegId first. benRegIdBefore is exclusive so the next page continues.
	// i_beneficiaryaddress.PermVillageId holds the Ni-kshay village id; the household villageid
	// does not, and can point at another village.
	// Two index lookups (see DETAILS_ID_OF_M): mappings pointing at the address by VanSerialNo and VanID,
	// and mappings by the same user pointing at it by primary key, with no VanSerialNo match.
	private static final String VILLAGE_PEOPLE_IDS_SQL = "SELECT p.beneficiary_id FROM ( "
			+ "SELECT m.BenRegId AS beneficiary_id "
			+ "FROM db_identity.i_beneficiaryaddress ad "
			+ "INNER JOIN db_identity.i_beneficiarymapping m "
			+ "  ON m.BenAddressID = ad.VanSerialNo AND m.VanID = ad.VanID "
			+ "WHERE m.Deleted = 0 AND ad.Deleted = 0 "
			+ "  AND ad.PermVillageId IN (:villageIds) "
			+ "  AND m.BenRegId < :benRegIdBefore "
			+ "UNION "
			+ "SELECT m.BenRegId "
			+ "FROM db_identity.i_beneficiaryaddress ad "
			+ "INNER JOIN db_identity.i_beneficiarymapping m "
			+ "  ON m.BenAddressID = ad.BenAddressID AND m.CreatedBy = ad.CreatedBy "
			+ "WHERE m.Deleted = 0 AND ad.Deleted = 0 "
			+ "  AND ad.PermVillageId IN (:villageIds) "
			+ "  AND m.BenRegId < :benRegIdBefore "
			+ "  AND NOT EXISTS (SELECT 1 FROM db_identity.i_beneficiaryaddress x "
			+ "    WHERE x.VanSerialNo = m.BenAddressID AND x.VanID = m.VanID) "
			+ ") p "
			+ "ORDER BY p.beneficiary_id DESC "
			+ "LIMIT ";

	private static final int ID_BATCH = 200;

	// "M. Tb detected" in a TrueNat / sputum result column (same check as the eligibility query)
	private static String detected(String column) {
		return "(LOWER(IFNULL(" + column + ", '')) LIKE '%detect%' "
				+ "AND LOWER(IFNULL(" + column + ", '')) NOT LIKE '%not detect%')";
	}

	// A TB-positive TrueNat / sputum result: "M. Tb detected" or "TB Positive"
	private static String positiveResult(String column) {
		return "(" + detected(column) + " OR LOWER(TRIM(IFNULL(" + column + ", ''))) = 'tb positive')";
	}

	// The beneficiary (BenRegId column) has a completed MTB order whose result is TB positive
	private static String positiveNaatOrder(String benRegIdColumn) {
		return "EXISTS (SELECT 1 FROM db_iemr.tb_diagnostic_order po "
				+ "JOIN db_iemr.tb_diagnostic_result pr "
				+ "  ON pr.external_order_id = po.external_order_id AND pr.deleted = 0 "
				+ "JOIN db_identity.m_beneficiaryregidmapping pm "
				+ "  ON pm.BeneficiaryID = po.beneficiary_id AND pm.Deleted = 0 "
				+ "WHERE pm.BenRegId = " + benRegIdColumn + " AND po.order_type IN ('MTB', 'MTB_PLUS') "
				+ "  AND po.status = 'COMPLETED' AND (po.deleted = 0 OR po.deleted IS NULL) "
				+ "  AND " + positiveResult("pr.result_summary") + ")";
	}

	// The beneficiary (BenRegId column) is TB positive by the same sources as
	// ELIGIBLE_BENEFICIARIES_SQL: a TB confirmed case, their latest tb_suspected row confirmed,
	// their latest Stop TB form TrueNat (else latest suspected sputum) result positive, or a
	// positive MTB order. The contacts phase uses it so a TB-positive member is never added as a contact.
	private static String tbPositive(String benRegIdColumn) {
		String latestForm = "(SELECT d2.truenat_result FROM db_iemr.tb_stoptb_diagnostics d2 "
				+ "WHERE d2.ben_reg_id = " + benRegIdColumn + " AND d2.deleted = 0 ORDER BY d2.id DESC LIMIT 1)";
		return "(EXISTS (SELECT 1 FROM db_iemr.tb_confirmed_cases c2 WHERE c2.benRegID = " + benRegIdColumn + ") "
				+ "OR IFNULL(" + latestSuspected("is_tb_confirmed", benRegIdColumn) + ", 0) = 1 "
				+ "OR IFNULL(" + latestSuspected("is_confirmed", benRegIdColumn) + ", 0) = 1 "
				+ "OR " + positiveResult("COALESCE(" + latestForm + ", "
						+ latestSuspected("sputum_test_result", benRegIdColumn) + ")") + " "
				+ "OR " + positiveNaatOrder(benRegIdColumn) + ")";
	}

	// One column of the beneficiary's latest tb_suspected row (same row as the eligibility query)
	private static String latestSuspected(String column, String benRegIdColumn) {
		return "(SELECT x2." + column + " FROM db_iemr.tb_suspected x2 "
				+ "WHERE x2.benRegID = " + benRegIdColumn + " OR x2.ben_id = " + benRegIdColumn + " "
				+ "ORDER BY x2.id DESC LIMIT 1)";
	}

	// X-ray results (lower case) treated as a clear chest X-ray by the contact gate.
	private static final String CLEAR_XRAY = "('normal', 'abnormal but not tb presumptive', "
			+ "'abnormal but tb not presumptive')";

	// Who on this page can be enrolled. The mapping points at one details row and one address
	// row (see DETAILS_ID_OF_M). The permanent address village already chose these people. Alive, and either no
	// Ni-kshay id yet or the last enrolment failed. Someone already enrolled, including a
	// TPT contact, is left out.
	private static final String ENROL_CANDIDATE_IDS_SQL = "SELECT DISTINCT m.BenRegId AS beneficiary_id "
			+ "FROM db_identity.i_beneficiarymapping m "
			+ "INNER JOIN db_identity.m_beneficiaryregidmapping mm "
			+ "  ON mm.BenRegId = m.BenRegId AND mm.Deleted = 0 "
			+ "INNER JOIN db_identity.i_beneficiarydetails d "
			+ "  ON d.BeneficiaryDetailsId = " + DETAILS_ID_OF_M + " AND d.Deleted = 0 "
			+ "INNER JOIN db_identity.i_beneficiaryaddress ad "
			+ "  ON ad.BenAddressID = " + ADDRESS_ID_OF_M + " AND ad.Deleted = 0 "
			+ "WHERE m.Deleted = 0 "
			+ "  AND m.BenRegId IN (:benRegIds) "
			+ "  AND IFNULL(d.is_death, 0) = 0 "
			+ "  AND NOT EXISTS (SELECT 1 FROM db_iemr.nikshay_beneficiary_phase_status done "
			+ "    WHERE done.ben_reg_id = m.BenRegId AND done.phase = 'ENROLMENT' AND done.status = 'DONE') "
			+ "  AND ( "
			+ "    IFNULL(NULLIF(TRIM(d.nikshayId), ''), '') = '' "
			+ "    OR EXISTS (SELECT 1 FROM db_iemr.nikshay_beneficiary_phase_status failed "
			+ "      WHERE failed.ben_reg_id = m.BenRegId AND failed.phase = 'ENROLMENT' "
			+ "        AND failed.status = 'FAILED') "
			+ "  ) "
			+ "ORDER BY m.BenRegId DESC";

	// TB-positive members of these households, from the latest household row of each person.
	// No details or address join: this only decides index versus TPT contact versus negative.
	private static final String POSITIVE_MEMBERS_SQL = "SELECT DISTINCT rm.houseoldId AS houseold_id, "
			+ "rm.BeneficiaryRegID AS beneficiary_id "
			+ "FROM db_identity.i_beneficiarydetails_rmnch rm "
			+ "WHERE rm.houseoldId IN (:householdIds) "
			+ "  AND rm.BeneficiaryRegID IS NOT NULL "
			+ "  AND (rm.Deleted = 0 OR rm.Deleted IS NULL) "
			+ "  AND rm.beneficiaryDetails_RmnchId = ( "
			+ "    SELECT MAX(r2.beneficiaryDetails_RmnchId) "
			+ "    FROM db_identity.i_beneficiarydetails_rmnch r2 "
			+ "    WHERE r2.BeneficiaryRegID = rm.BeneficiaryRegID "
			+ "      AND r2.houseoldId IS NOT NULL "
			+ "      AND (r2.Deleted = 0 OR r2.Deleted IS NULL)) "
			+ "  AND " + tbPositive("rm.BeneficiaryRegID");

	// The given beneficiaries with the eligibility query's columns, whether or not they have a
	// Ni-kshay ID (the CONTACTS phase reads index patients enrolled earlier)
	private static final String BENEFICIARIES_BY_BEN_REG_IDS_SQL = BENEFICIARY_COLUMNS_SQL
			+ "WHERE m.Deleted = 0 "
			+ "  AND m.BenRegId IN (:benRegIds) "
			+ "ORDER BY m.BenRegId";

	// Each beneficiary's latest episode row (V133): the episode tests and contacts go to
	private static final String LATEST_EPISODES_SQL = "SELECT e.ben_reg_id, e.nikshay_id, e.episode_id, "
			+ "e.link_status, e.flow_scenario, e.stage_found, e.device_id "
			+ "FROM db_iemr.nikshay_beneficiary_episode e "
			+ "WHERE e.id IN ( "
			+ "    SELECT MAX(e2.id) FROM db_iemr.nikshay_beneficiary_episode e2 "
			+ "    WHERE e2.ben_reg_id IN (:benRegIds) GROUP BY e2.ben_reg_id)";

	// Members of the given households, each from their latest household (rmnch) row, with their
	// latest tb_screening row (also used for their symptoms when added as a contact). Same member
	// joins as Q3 / screening join as Q2 of NIKSHAY_ENROLLMENT.sql.
	private static final String HOUSEHOLD_MEMBERS_SQL = "SELECT "
			+ "  rm.houseoldId, "
			+ "  rm.BeneficiaryRegID AS beneficiary_id, "
			+ "  COALESCE(d.FirstName, d2.FirstName) AS FirstName, "
			+ "  NULLIF(TRIM(CONCAT_WS(' ', COALESCE(d.MiddleName, d2.MiddleName), COALESCE(d.LastName, d2.LastName))), '') AS LastName, "
			+ "  TIMESTAMPDIFF(YEAR, COALESCE(d.DOB, d2.DOB), CURDATE()) AS Age, "
			+ "  DATE_FORMAT(COALESCE(d.DOB, d2.DOB), '%d-%m-%Y') AS DateOfBirth, "
			+ "  CASE "
			+ "    WHEN UPPER(IFNULL(COALESCE(d.Gender, d2.Gender), '')) LIKE 'M%' THEN 'Male' "
			+ "    WHEN UPPER(IFNULL(COALESCE(d.Gender, d2.Gender), '')) LIKE 'F%' THEN 'Female' "
			+ "    WHEN UPPER(IFNULL(COALESCE(d.Gender, d2.Gender), '')) LIKE 'T%' THEN 'Transgender' "
			+ "    ELSE NULL "
			+ "  END AS Gender, "
			+ "  COALESCE(c.PreferredPhoneNum, c.PhoneNum1, c.EmergencyContactNum) AS PrimaryPhone, "
			+ "  NULLIF(TRIM(COALESCE(d.nikshayId, d2.nikshayId)), '') AS NikshayId, "
			+ "  CASE "
			+ "    WHEN UPPER(TRIM(IFNULL(COALESCE(d.community, d2.community), ''))) IN ('SC', 'ST') "
			+ "      THEN UPPER(TRIM(COALESCE(d.community, d2.community))) "
			+ "    ELSE 'Others' "
			+ "  END AS caste, "
			// Same symptom and HIV mapping as the eligibility query
			+ "  CASE "
			+ "    WHEN CONCAT_WS(',', "
			+ "      IF(LOWER(TRIM(IFNULL(scr.cough_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Cough for more than 2 weeks', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.fever_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Fever', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.weight_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Weight loss', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.sweats_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Night sweats', NULL) "
			+ "    ) = '' THEN 'Asymptomatic,' "
			+ "    ELSE CONCAT(CONCAT_WS(',', "
			+ "      IF(LOWER(TRIM(IFNULL(scr.cough_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Cough for more than 2 weeks', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.fever_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Fever', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.weight_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Weight loss', NULL), "
			+ "      IF(LOWER(TRIM(IFNULL(scr.sweats_check, ''))) IN ('1', 'yes', 'y', 'true'), 'Night sweats', NULL) "
			+ "    ), ',') "
			+ "  END AS Symptom, "
			+ "  CASE "
			+ "    WHEN UPPER(IFNULL(scr.hiv_status, '')) IN ('POSITIVE', 'REACTIVE', 'R') THEN 'Reactive' "
			+ "    WHEN UPPER(IFNULL(scr.hiv_status, '')) IN ('NEGATIVE', 'NON-REACTIVE', 'NON REACTIVE', 'NR') THEN 'Non-Reactive' "
			+ "    ELSE 'Unknown' "
			+ "  END AS HIVStatus, "
			+ "  IF(scr.id IS NULL, 0, 1) AS TbScreened, "
			+ "  scr.visit_date AS ScreeningDate "
			+ "FROM db_identity.i_beneficiarydetails_rmnch rm "
			+ "LEFT JOIN db_identity.i_beneficiarydetails d "
			+ "  ON d.BeneficiaryRegID = rm.BeneficiaryRegID AND (d.Deleted = 0 OR d.Deleted IS NULL) "
			+ "LEFT JOIN db_identity.i_beneficiarymapping map "
			+ "  ON map.BenRegId = rm.BeneficiaryRegID AND map.Deleted = 0 "
			+ "LEFT JOIN db_identity.i_beneficiarydetails d2 "
			+ "  ON d2.BeneficiaryDetailsId = " + DETAILS_ID_OF_MAP + " AND d2.Deleted = 0 "
			+ "LEFT JOIN db_identity.i_beneficiarycontacts c "
			+ "  ON c.BenContactsID = " + CONTACTS_ID_OF_MAP + " "
			+ "LEFT JOIN db_iemr.tb_screening scr "
			+ "  ON scr.id = ( "
			+ "    SELECT s2.id FROM db_iemr.tb_screening s2 "
			+ "    WHERE s2.ben_reg_id = rm.BeneficiaryRegID AND s2.deleted = 0 "
			+ "    ORDER BY s2.id DESC LIMIT 1) "
			+ "WHERE rm.houseoldId IN (:householdIds) "
			+ "  AND rm.BeneficiaryRegID IS NOT NULL "
			+ "  AND (rm.Deleted = 0 OR rm.Deleted IS NULL) "
			+ "  AND rm.beneficiaryDetails_RmnchId = ( "
			+ "    SELECT MAX(r2.beneficiaryDetails_RmnchId) "
			+ "    FROM db_identity.i_beneficiarydetails_rmnch r2 "
			+ "    WHERE r2.BeneficiaryRegID = rm.BeneficiaryRegID "
			+ "      AND r2.houseoldId IS NOT NULL "
			+ "      AND (r2.Deleted = 0 OR r2.Deleted IS NULL) "
			+ "  ) "
			+ "ORDER BY rm.houseoldId, rm.BeneficiaryRegID";

	// Q5 of NIKSHAY_ENROLLMENT.sql: write the Ni-kshay ID back to the beneficiary, and to their
	// tb_suspected / tb_stoptb_diagnostics rows that don't have one yet
	// Read first, then update by primary key: MySQL rejects an UPDATE whose subquery reads the
	// same table (error 1093)
	private static final String BEN_DETAILS_ID_SQL = "SELECT " + DETAILS_ID_OF_M + " AS details_id "
			+ "FROM db_identity.i_beneficiarymapping m "
			+ "WHERE m.BenRegId = :benRegId AND m.Deleted = 0 "
			+ "ORDER BY m.BenMapId DESC LIMIT 1";

	private static final String SAVE_ID_ON_BEN_DETAILS_SQL = "UPDATE db_identity.i_beneficiarydetails "
			+ "SET nikshayId = :nikshayId, nikshayCreatedByAmrit = :createdByAmrit "
			+ "WHERE BeneficiaryDetailsId = :detailsId";

	private static final String SAVE_ID_ON_TB_SUSPECTED_SQL = "UPDATE db_iemr.tb_suspected "
			+ "SET nikshay_id = :nikshayId, nikshay_created_by_amrit = :createdByAmrit "
			+ "WHERE (benRegID = :benRegId OR ben_id = :benRegId) "
			+ "  AND (nikshay_id IS NULL OR TRIM(nikshay_id) = '')";

	// One row per enrolment (V133); BeneficiaryID is looked up from the BenRegId
	private static final String EPISODE_EXISTS_SQL = "SELECT COUNT(*) FROM db_iemr.nikshay_beneficiary_episode "
			+ "WHERE ben_reg_id = :benRegId";

	// A retry updates the latest episode. A new Ni-kshay episode (NEW_EPISODE) still inserts.
	private static final String UPDATE_EPISODE_SQL = "UPDATE db_iemr.nikshay_beneficiary_episode e "
			+ "JOIN (SELECT MAX(id) AS id FROM db_iemr.nikshay_beneficiary_episode "
			+ "      WHERE ben_reg_id = :benRegId) latest ON latest.id = e.id "
			+ "SET e.nikshay_id = :nikshayId, e.episode_id = :episodeId, e.link_status = :linkStatus, "
			+ "e.flow_scenario = :flowScenario, e.stage_found = :stageFound, e.device_id = :deviceId";

	private static final String ADD_EPISODE_SQL = "INSERT INTO db_iemr.nikshay_beneficiary_episode "
			+ "(beneficiary_id, ben_reg_id, nikshay_id, episode_id, link_status, flow_scenario, stage_found, device_id, "
			+ "created_by) "
			+ "VALUES (( "
			+ "    SELECT r.BeneficiaryID FROM db_identity.m_beneficiaryregidmapping r "
			+ "    WHERE r.BenRegId = :benRegId AND r.Deleted = 0 LIMIT 1), "
			+ "  :benRegId, :nikshayId, :episodeId, :linkStatus, :flowScenario, :stageFound, :deviceId, :createdBy)";

	private static final String SAVE_ID_ON_DIAGNOSTICS_SQL = "UPDATE db_iemr.tb_stoptb_diagnostics "
			+ "SET nikshay_id = :nikshayId "
			+ "WHERE ben_reg_id = :benRegId AND deleted = 0 "
			+ "  AND (nikshay_id IS NULL OR TRIM(nikshay_id) = '')";

	@Autowired
	private DataSource dataSource;

	/** Step 1. Village ids that have a usable active NAAT login. */
	public List<Integer> findNaatLoginVillageIds() {
		JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
		List<Integer> villageIds = new ArrayList<>();
		for (Number villageId : jdbcTemplate.query(NAAT_VILLAGE_IDS_SQL,
				(rs, rowNum) -> (Number) rs.getObject("village_id"))) {
			if (villageId != null) {
				villageIds.add(villageId.intValue());
			}
		}
		return villageIds;
	}

	/**
	 * Step 2. One page of people whose permanent address village is one of these villages.
	 * Pass Long.MAX_VALUE for the first page. The next page uses the last id from this page.
	 */
	public List<Long> findVillageBenRegIds(List<Integer> villageIds, long benRegIdBefore, int limit) {
		if (villageIds.isEmpty() || limit <= 0) {
			return new ArrayList<>();
		}
		int pageSize = Math.min(limit, ID_BATCH);
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		MapSqlParameterSource params = new MapSqlParameterSource();
		params.addValue("villageIds", villageIds);
		params.addValue("benRegIdBefore", benRegIdBefore);
		return longIds(namedJdbcTemplate.query(VILLAGE_PEOPLE_IDS_SQL + pageSize,
				params, (rs, rowNum) -> (Number) rs.getObject("beneficiary_id")));
	}

	/**
	 * Which of these people can be enrolled on this run: alive, details and address found,
	 * no finished enrolment, and either no Ni-kshay id or a failed enrolment.
	 */
	public List<Long> findEnrolCandidateBenRegIds(List<Long> benRegIds) {
		return idsInBatches(ENROL_CANDIDATE_IDS_SQL, "benRegIds", benRegIds);
	}

	/**
	 * TB-positive people in these households. Key is BenRegId, value is houseoldId. A person
	 * who is positive is enrolled as the index. Anyone else in that household is a TPT contact,
	 * not a separate enrolment.
	 */
	public Map<Long, Long> findTbPositiveMemberHouseholds(List<Long> householdIds) {
		Map<Long, Long> positive = new HashMap<>();
		if (householdIds.isEmpty()) {
			return positive;
		}
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		for (List<Long> batch : batches(householdIds, ID_BATCH)) {
			namedJdbcTemplate.query(POSITIVE_MEMBERS_SQL, new MapSqlParameterSource("householdIds", batch), rs -> {
				Long benRegId = rs.getObject("beneficiary_id", Long.class);
				Long houseoldId = rs.getObject("houseold_id", Long.class);
				if (benRegId != null && houseoldId != null) {
					positive.put(benRegId, houseoldId);
				}
			});
		}
		return positive;
	}

	/**
	 * Returns the given beneficiaries (by BenRegId), each with the other members of their
	 * household, whether or not they have a Ni-kshay ID.
	 */
	public List<NikshayIdGenerateBeneficiaryDTO> findBeneficiariesByBenRegIds(List<Long> benRegIds) {
		return findBeneficiariesByBenRegIds(benRegIds, true);
	}

	/**
	 * The full enrolment columns for these ids, read in batches. Household members are attached
	 * when the caller still records contacts of an index who is not enrolled.
	 */
	public List<NikshayIdGenerateBeneficiaryDTO> findBeneficiariesByBenRegIds(List<Long> benRegIds,
			boolean attachMembers) {
		List<NikshayIdGenerateBeneficiaryDTO> beneficiaries = new ArrayList<>();
		if (benRegIds.isEmpty()) {
			return beneficiaries;
		}
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		for (List<Long> batch : batches(benRegIds, ID_BATCH)) {
			List<NikshayIdGenerateBeneficiaryDTO> rows = namedJdbcTemplate.query(BENEFICIARIES_BY_BEN_REG_IDS_SQL,
					new MapSqlParameterSource("benRegIds", batch), (rs, rowNum) -> mapRow(rs));
			if (attachMembers) {
				addHouseholdMembers(rows);
			}
			beneficiaries.addAll(rows);
		}
		return beneficiaries;
	}

	private List<Long> idsInBatches(String sql, String paramName, List<Long> ids) {
		List<Long> found = new ArrayList<>();
		if (ids.isEmpty()) {
			return found;
		}
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		for (List<Long> batch : batches(ids, ID_BATCH)) {
			found.addAll(longIds(namedJdbcTemplate.query(sql, new MapSqlParameterSource(paramName, batch),
					(rs, rowNum) -> (Number) rs.getObject("beneficiary_id"))));
		}
		return found;
	}

	private static List<Long> longIds(List<Number> values) {
		List<Long> ids = new ArrayList<>();
		for (Number value : values) {
			if (value != null) {
				ids.add(value.longValue());
			}
		}
		return ids;
	}

	private static <T> List<List<T>> batches(List<T> items, int size) {
		List<List<T>> batches = new ArrayList<>();
		for (int start = 0; start < items.size(); start += size) {
			batches.add(new ArrayList<>(items.subList(start, Math.min(start + size, items.size()))));
		}
		return batches;
	}

	/**
	 * Returns each given beneficiary's latest enrolment (nikshay_beneficiary_episode), by
	 * BenRegId. A beneficiary never enrolled has no entry.
	 */
	public Map<Long, NikshayEnrollResult> findLatestEpisodes(List<Long> benRegIds) {
		Map<Long, NikshayEnrollResult> episodes = new HashMap<>();
		if (benRegIds.isEmpty()) {
			return episodes;
		}
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		List<NikshayEnrollResult> rows = namedJdbcTemplate.query(LATEST_EPISODES_SQL,
				new MapSqlParameterSource("benRegIds", benRegIds), (rs, rowNum) -> mapEpisodeRow(rs));
		for (NikshayEnrollResult row : rows) {
			episodes.put(row.getBeneficiaryId(), row);
		}
		return episodes;
	}

	private NikshayEnrollResult mapEpisodeRow(ResultSet rs) throws SQLException {
		NikshayEnrollResult result = new NikshayEnrollResult(rs.getObject("ben_reg_id", Long.class),
				rs.getString("nikshay_id"), rs.getString("episode_id"), NikshayLinkStatus.valueOf(rs.getString("link_status")),
				rs.getString("stage_found"), rs.getObject("device_id", Integer.class));
		result.setFlowScenario(NikshayFlowScenario.valueOf(rs.getString("flow_scenario")));
		return result;
	}

	// Loads the members of all the beneficiaries' households in one query and adds each
	// beneficiary's household members to it, leaving out the beneficiary themself.
	private void addHouseholdMembers(List<NikshayIdGenerateBeneficiaryDTO> beneficiaries) {
		List<Long> householdIds = new ArrayList<>();
		for (NikshayIdGenerateBeneficiaryDTO beneficiary : beneficiaries) {
			if (beneficiary.getHouseoldId() != null && !householdIds.contains(beneficiary.getHouseoldId())) {
				householdIds.add(beneficiary.getHouseoldId());
			}
		}
		if (householdIds.isEmpty()) {
			return;
		}
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		List<NikshayHouseholdMemberDTO> members = namedJdbcTemplate.query(HOUSEHOLD_MEMBERS_SQL,
				new MapSqlParameterSource("householdIds", householdIds), (rs, rowNum) -> mapMemberRow(rs));

		Map<Long, List<NikshayHouseholdMemberDTO>> membersByHousehold = new HashMap<>();
		for (NikshayHouseholdMemberDTO member : members) {
			List<NikshayHouseholdMemberDTO> householdMembers = membersByHousehold.get(member.getHouseoldId());
			if (householdMembers == null) {
				householdMembers = new ArrayList<>();
				membersByHousehold.put(member.getHouseoldId(), householdMembers);
			}
			householdMembers.add(member);
		}

		for (NikshayIdGenerateBeneficiaryDTO beneficiary : beneficiaries) {
			List<NikshayHouseholdMemberDTO> householdMembers = membersByHousehold.get(beneficiary.getHouseoldId());
			if (householdMembers == null) {
				continue;
			}
			for (NikshayHouseholdMemberDTO member : householdMembers) {
				if (!member.getBeneficiaryId().equals(beneficiary.getBeneficiaryId())) {
					beneficiary.getHouseholdMembers().add(member);
				}
			}
		}
	}

	/**
	 * Saves an enrolment: the person's Ni-kshay ID on the beneficiary (Q5) and a new
	 * nikshay_beneficiary_episode row. Commits as soon as this person is done, even when
	 * the caller has a transaction open, so a later failure cannot roll the id back after
	 * Ni-kshay has already created it. nikshayCreatedByAmrit is true only when TBMJA
	 * created the person's record (NEW). Returns the number of i_beneficiarydetails rows
	 * updated (0 when the identity record is not found).
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public int saveEnrollment(NikshayEnrollResult result) {
		NamedParameterJdbcTemplate namedJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
		MapSqlParameterSource params = new MapSqlParameterSource();
		params.addValue("benRegId", result.getBeneficiaryId());
		params.addValue("nikshayId", result.getNikshayId());
		params.addValue("createdByAmrit", result.getLinkStatus() == NikshayLinkStatus.NEW ? 1 : 0);
		params.addValue("episodeId", result.getEpisodeId());
		params.addValue("linkStatus", result.getLinkStatus().name());
		params.addValue("flowScenario", result.getFlowScenario().name());
		params.addValue("stageFound", result.getStageFound());
		params.addValue("deviceId", result.getDeviceId());
		params.addValue("createdBy", "NikshayIdGeneration");
		List<Long> detailsIds = longIds(namedJdbcTemplate.query(BEN_DETAILS_ID_SQL, params,
				(rs, rowNum) -> (Number) rs.getObject("details_id")));
		int updated = 0;
		if (!detailsIds.isEmpty()) {
			params.addValue("detailsId", detailsIds.get(0));
			updated = namedJdbcTemplate.update(SAVE_ID_ON_BEN_DETAILS_SQL, params);
		}
		namedJdbcTemplate.update(SAVE_ID_ON_TB_SUSPECTED_SQL, params);
		namedJdbcTemplate.update(SAVE_ID_ON_DIAGNOSTICS_SQL, params);
		Integer existing = namedJdbcTemplate.queryForObject(EPISODE_EXISTS_SQL, params, Integer.class);
		if (existing != null && existing > 0 && result.getLinkStatus() != NikshayLinkStatus.NEW_EPISODE) {
			namedJdbcTemplate.update(UPDATE_EPISODE_SQL, params);
		} else {
			namedJdbcTemplate.update(ADD_EPISODE_SQL, params);
		}
		return updated;
	}

	// Sputum (MTB or Rif) and chest X-ray state for each BenRegId, from tb_diagnostic_order.
	// xray_clear: the latest completed chest X-ray result is negative (CLEAR_XRAY);
	// tb_positive: TB positive by any source index eligibility uses (tbPositive).
	private static final String DIAGNOSIS_GATE_SQL = """
			SELECT m.BenRegId AS ben_reg_id,
			       MAX(CASE WHEN o.order_type IN ('MTB', 'MTB_PLUS', 'MDR_RIF') AND o.status = 'COMPLETED'
			                 AND NULLIF(TRIM(r.result_summary), '') IS NOT NULL THEN 1 ELSE 0 END) AS sputum_done,
			       """ + tbPositive("m.BenRegId") + """
			 AS tb_positive,
			       MAX(CASE WHEN o.order_type IN ('MTB', 'MTB_PLUS', 'MDR_RIF') AND o.status IN ('CLOSED', 'REFUSED')
			                 THEN 1 ELSE 0 END) AS sputum_closed,
			       IFNULL((SELECT LOWER(TRIM(rx.result_summary))
			               FROM db_iemr.tb_diagnostic_order ox
			               JOIN db_iemr.tb_diagnostic_result rx
			                 ON rx.external_order_id = ox.external_order_id AND rx.deleted = 0
			               WHERE ox.beneficiary_id = m.BeneficiaryID AND ox.order_type = 'XRAY_CHEST'
			                 AND ox.status = 'COMPLETED' AND (ox.deleted = 0 OR ox.deleted IS NULL)
			                 AND NULLIF(TRIM(rx.result_summary), '') IS NOT NULL
			               ORDER BY ox.created_date DESC, ox.id DESC LIMIT 1) IN """ + CLEAR_XRAY + """
			, 0) AS xray_clear,
			       MAX(CASE WHEN o.order_type = 'XRAY_CHEST' AND o.status = 'COMPLETED'
			                 AND NULLIF(TRIM(r.result_summary), '') IS NOT NULL THEN 1 ELSE 0 END) AS xray_done,
			       MAX(CASE WHEN o.order_type = 'XRAY_CHEST' AND o.status IN ('CLOSED', 'REFUSED')
			                 THEN 1 ELSE 0 END) AS xray_closed,
			       MAX(CASE WHEN o.order_type = 'XRAY_CHEST' AND (
			                  LOWER(IFNULL(o.reason_to_close, '')) LIKE '%pregnan%'
			                  OR LOWER(IFNULL(o.reason_to_close, '')) LIKE '%child%'
			                  OR LOWER(TRIM(IFNULL(o.reason_to_close, ''))) = 'kid')
			                 THEN 1 ELSE 0 END) AS xray_skip
			FROM db_identity.m_beneficiaryregidmapping m
			LEFT JOIN db_iemr.tb_diagnostic_order o
			  ON o.beneficiary_id = m.BeneficiaryID AND (o.deleted = 0 OR o.deleted IS NULL)
			LEFT JOIN db_iemr.tb_diagnostic_result r
			  ON r.external_order_id = o.external_order_id AND r.deleted = 0
			WHERE m.BenRegId IN (:benRegIds) AND m.Deleted = 0
			GROUP BY m.BenRegId, m.BeneficiaryID
			""";

	/** Chest X-ray and sputum state for each given BenRegId. A BenRegId with no orders is absent. */
	public Map<Long, NikshayDiagnosisGate> findDiagnosisGate(List<Long> benRegIds) {
		Map<Long, NikshayDiagnosisGate> gates = new HashMap<>();
		if (benRegIds == null || benRegIds.isEmpty()) {
			return gates;
		}
		List<Map.Entry<Long, NikshayDiagnosisGate>> rows = new NamedParameterJdbcTemplate(dataSource).query(
				DIAGNOSIS_GATE_SQL, new MapSqlParameterSource("benRegIds", benRegIds), (rs, rowNum) -> {
					NikshayDiagnosisGate gate = new NikshayDiagnosisGate();
					gate.setSputumDone(rs.getInt("sputum_done") == 1);
					gate.setTbPositive(rs.getInt("tb_positive") == 1);
					gate.setSputumClosed(rs.getInt("sputum_closed") == 1);
					gate.setXrayClear(rs.getInt("xray_clear") == 1);
					gate.setXrayDone(rs.getInt("xray_done") == 1);
					gate.setXrayClosed(rs.getInt("xray_closed") == 1);
					gate.setXraySkip(rs.getInt("xray_skip") == 1);
					return Map.entry(rs.getObject("ben_reg_id", Long.class), gate);
				});
		for (Map.Entry<Long, NikshayDiagnosisGate> row : rows) {
			gates.put(row.getKey(), row.getValue());
		}
		return gates;
	}

	private NikshayHouseholdMemberDTO mapMemberRow(ResultSet rs) throws SQLException {
		NikshayHouseholdMemberDTO member = new NikshayHouseholdMemberDTO();
		member.setBeneficiaryId(rs.getObject("beneficiary_id", Long.class));
		member.setHouseoldId(rs.getObject("houseoldId", Long.class));
		member.setFirstName(rs.getString("FirstName"));
		member.setLastName(rs.getString("LastName"));
		member.setAge(rs.getObject("Age", Integer.class));
		member.setDateOfBirth(rs.getString("DateOfBirth"));
		member.setGender(rs.getString("Gender"));
		member.setPrimaryPhone(rs.getString("PrimaryPhone"));
		member.setNikshayId(rs.getString("NikshayId"));
		member.setCaste(rs.getString("caste"));
		member.setSymptom(rs.getString("Symptom"));
		member.setHivStatus(rs.getString("HIVStatus"));
		member.setTbScreened(rs.getInt("TbScreened") == 1);
		member.setScreeningDate(rs.getTimestamp("ScreeningDate"));
		return member;
	}

	private NikshayIdGenerateBeneficiaryDTO mapRow(ResultSet rs) throws SQLException {
		NikshayIdGenerateBeneficiaryDTO dto = new NikshayIdGenerateBeneficiaryDTO();
		dto.setBeneficiaryId(rs.getObject("beneficiary_id", Long.class));
		dto.setHouseoldId(rs.getObject("houseoldId", Long.class));
		dto.setFirstName(rs.getString("FirstName"));
		dto.setLastName(rs.getString("LastName"));
		dto.setFathersName(rs.getString("FathersName"));
		dto.setAge(rs.getObject("Age", Integer.class));
		dto.setDateOfBirth(rs.getString("DateOfBirth"));
		dto.setGender(rs.getString("Gender"));
		dto.setPrimaryPhone(rs.getString("PrimaryPhone"));
		dto.setAddress(rs.getString("Address"));
		dto.setPincode(rs.getString("Pincode"));
		dto.setArea(rs.getString("Area"));
		dto.setMaritalStatus(rs.getString("MaritalStatus"));
		dto.setOccupation(rs.getString("Occupation"));
		dto.setSocioeconomicStatus(rs.getString("SocioeconomicStatus"));
		dto.setCaste(rs.getString("caste"));
		dto.setKeyPopulation(rs.getString("KeyPopulation"));
		dto.setSymptom(rs.getString("Symptom"));
		dto.setHivStatus(rs.getString("HIVStatus"));
		dto.setResidenceHierarchyId(rs.getObject("ResidenceHierarchyId", Long.class));
		dto.setNikshayVillageId(rs.getObject("nikshay_village_id", Integer.class));
		dto.setNikshayVillageName(rs.getString("nikshay_village_name"));
		dto.setNikshayStateId(rs.getObject("nikshay_state_id", Long.class));
		dto.setNikshayDistrictId(rs.getObject("nikshay_district_id", Long.class));
		dto.setNikshayTuId(rs.getObject("nikshay_tu_id", Long.class));
		dto.setSelectedHierarchyId(rs.getObject("SelectedHierarchyId", Long.class));
		return dto;
	}
}
