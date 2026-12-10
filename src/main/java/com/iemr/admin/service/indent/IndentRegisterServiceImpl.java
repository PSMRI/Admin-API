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
package com.iemr.admin.service.indent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.sql.Date;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.iemr.admin.data.indent.Indent;
import com.iemr.admin.data.indent.IndentItem;
import com.iemr.admin.model.indent.IndentListFilter;
import com.iemr.admin.repo.indent.IndentLookupDao;
import com.iemr.admin.repo.indent.IndentRegisterDao;
import com.iemr.admin.service.indent.IndentViewBuilder.View;

@Service
public class IndentRegisterServiceImpl implements IndentRegisterService {

	private static final int MAX_EXPORT_LINES = 10000;
	private static final int MAX_RANGE_DAYS = 366;

	private final IndentAccess access;
	private final IndentLookupDao lookup;
	private final IndentRegisterDao listDao;
	private final IndentViewBuilder views;

	public IndentRegisterServiceImpl(IndentAccess access, IndentLookupDao lookup, IndentRegisterDao listDao,
			IndentViewBuilder views) {
		this.access = access;
		this.lookup = lookup;
		this.listDao = listDao;
		this.views = views;
	}

	/* ================================================================== */
	/* 20. Register */
	/* ================================================================== */

	@Override
	@Transactional(readOnly = true)
	public String getRegister(Integer userId, IndentListFilter filter) {
		IndentListFilter f = filter == null ? new IndentListFilter() : filter;
		IndentRegisterDao.Criteria c = criteria(access.registerScopeFor(userId, f.getUsrMappingId(), f.getServiceID()), f);
		c.orToUserId = userId;
		int pageNo = f.getPageNo() == null || f.getPageNo() < 1 ? 1 : f.getPageNo();
		int pageSize = f.getPageSize() == null || f.getPageSize() < 1 ? IndentServiceImpl.DEFAULT_PAGE_SIZE
				: Math.min(f.getPageSize(), IndentServiceImpl.MAX_PAGE_SIZE);

		long total = listDao.count(c);
		List<Indent> indents = total == 0 ? new ArrayList<>()
				: listDao.find(c, sort(f), (pageNo - 1) * pageSize, pageSize);
		views.enrichHeaders(indents);
		Map<Integer, long[]> totals = listDao
				.lineTotals(indents.stream().map(Indent::getIndentId).collect(Collectors.toList()));
		Map<Integer, String[]> locations = locations(indents);

		JsonArray rows = new JsonArray();
		for (Indent i : indents) {
			rows.add(row(i, totals.get(i.getIndentId()), locations.get(i.getFromFacilityId())));
		}
		JsonObject out = IndentViewBuilder.page(total, pageNo, pageSize, rows);
		out.add("summary", summary(c));
		out.addProperty("pendingAlertDays", views.getPendingAlertDays());
		return out.toString();
	}

	private JsonObject row(Indent i, long[] totals, String[] loc) {
		JsonObject o = views.toRow(i, totals, View.VIEWER);
		o.addProperty("stateName", loc == null ? null : loc[0]);
		o.addProperty("districtName", loc == null ? null : loc[1]);
		o.addProperty("blockName", loc == null ? null : loc[2]);
		o.add("actionDate", o.get("actionedDate"));
		o.addProperty("actionByName", i.getActionedByName());
		return o;
	}

	private JsonObject summary(IndentRegisterDao.Criteria c) {
		Map<String, Long> byStatus = listDao.countByStatus(c);
		JsonObject s = new JsonObject();
		s.addProperty("submitted", byStatus.getOrDefault(Indent.STATUS_SUBMITTED, 0L));
		s.addProperty("hold", byStatus.getOrDefault(Indent.STATUS_HOLD, 0L));
		s.addProperty("approved", byStatus.getOrDefault(Indent.STATUS_APPROVED, 0L));
		s.addProperty("partiallyApproved", byStatus.getOrDefault(Indent.STATUS_PARTIALLY_APPROVED, 0L));
		s.addProperty("rejected", byStatus.getOrDefault(Indent.STATUS_REJECTED, 0L));
		s.addProperty("fulfilled", byStatus.getOrDefault(Indent.STATUS_FULFILLED, 0L));
		s.addProperty("cancelled", byStatus.getOrDefault(Indent.STATUS_CANCELLED, 0L));
		s.addProperty("pendingAlert", listDao.countPendingAlerts(c, views.alertCutoff()));
		return s;
	}

	/* ================================================================== */
	/* 21. Export (one row per line) */
	/* ================================================================== */

	@Override
	@Transactional(readOnly = true)
	public ExportFile exportRegister(Integer userId, IndentListFilter filter, String format) {
		IndentListFilter f = filter == null ? new IndentListFilter() : filter;
		String fmt = format == null ? "xlsx" : format.trim().toLowerCase(Locale.ROOT);
		if (!fmt.equals("xlsx") && !fmt.equals("excel") && !fmt.equals("pdf")) {
			throw IndentException.badRequest("format must be xlsx or pdf");
		}
		IndentAccess.Scope scope = access.registerScopeFor(userId, f.getUsrMappingId(), f.getServiceID());
		IndentRegisterDao.Criteria c = criteria(scope, f);
		c.orToUserId = userId;
		long lineCount = listDao.countLines(c);
		if (lineCount > MAX_EXPORT_LINES) {
			throw IndentException.badRequest("The export has " + lineCount + " lines; the limit is "
					+ MAX_EXPORT_LINES + ". Choose a smaller date range.");
		}
		List<Indent> indents = listDao.find(c, sort(f), 0, MAX_EXPORT_LINES);
		views.enrichWithLines(indents, View.VIEWER);
		Map<Integer, String[]> locations = locations(indents);

		SimpleDateFormat d = new SimpleDateFormat("dd-MM-yyyy");
		SimpleDateFormat dt = new SimpleDateFormat("dd-MM-yyyy HH:mm");
		String[] headers = { "Indent No.", "Indent Date", "Indent Type", "State", "District", "Block", "From Store",
				"To Store", "Store Manager", "Indent Status", "Submitted On", "Action Date", "Action By",
				"Fulfilled On", "Pending Days", "Pending Alert", "Item / Asset", "Asset Model", "Requested Qty",
				"Approved Qty", "Fulfilled Qty", "Line Status", "Reason" };
		List<String[]> rows = new ArrayList<>();
		for (Indent i : indents) {
			String[] loc = locations.getOrDefault(i.getFromFacilityId(), new String[3]);
			List<IndentItem> lines = i.getItems().isEmpty() ? List.of(new IndentItem()) : i.getItems();
			for (IndentItem li : lines) {
				String name = li.getItemName() != null ? li.getItemName() : li.getAssetName();
				rows.add(new String[] { i.getIndentNumber(), fmt(d, i.getIndentDate()),
						Indent.TYPE_ASSETS.equals(i.getIndentType()) ? "Assets" : "Consumables / Medicines", loc[0],
						loc[1], loc[2], i.getFromStoreName(), i.getToStoreName(), i.getStoreManagerName(),
						i.getStatus(), fmt(dt, i.getSubmittedDate()), fmt(dt, i.getActionedDate()),
						i.getActionedByName(), fmt(dt, i.getFulfilledDate()),
						i.getPendingDays() == null ? "" : String.valueOf(i.getPendingDays()),
						Boolean.TRUE.equals(i.getPendingAlert()) ? "Yes" : "No", name, li.getAssetModel(),
						num(li.getRequestedQty()), num(li.getApprovedQty()), num(li.getFulfilledQty()),
						li.getStatus(), li.getActionReason() });
			}
		}

		String stamp = fileStamp(c.dateFrom, c.dateTo);
		if (fmt.equals("pdf")) {
			int[] cols = { 0, 1, 6, 7, 9, 14, 16, 17, 18, 19, 20, 21, 22 };
			int[] widths = { 20, 10, 18, 18, 14, 5, 20, 12, 6, 6, 6, 14, 22 };
			String[] h = new String[cols.length];
			List<String[]> pdfRows = new ArrayList<>();
			for (int k = 0; k < cols.length; k++) {
				h[k] = headers[cols[k]].replace("Requested Qty", "Req").replace("Approved Qty", "Appr")
						.replace("Fulfilled Qty", "Sent").replace("Pending Days", "Days")
						.replace("Indent Status", "Status").replace("Indent Date", "Date");
			}
			for (String[] r : rows) {
				String[] p = new String[cols.length];
				for (int k = 0; k < cols.length; k++) {
					p[k] = r[cols[k]];
				}
				pdfRows.add(p);
			}
			byte[] pdf = SimplePdfWriter.table("Indent Register - " + scope.label + " - " + stamp + " - "
					+ indents.size() + " indent(s), " + rows.size() + " line(s)", h, widths, pdfRows);
			return new ExportFile(pdf, "Indent_Register_" + stamp + ".pdf", "application/pdf");
		}
		return new ExportFile(xlsx(headers, rows), "Indent_Register_" + stamp + ".xlsx",
				"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
	}

	/* ================================================================== */
	/* Criteria */
	/* ================================================================== */

	private IndentRegisterDao.Criteria criteria(IndentAccess.Scope scope, IndentListFilter f) {
		IndentRegisterDao.Criteria c = new IndentRegisterDao.Criteria();
		c.scope = scope.all ? null : scope.storeIds;
		// the caller's own indents (raised from their own stores) show whatever location is picked
		c.ownFromIn = scope.ownStores;
		c.includeOwnDrafts = false; // Draft is never returned
		c.fromFacilityId = f.getFromFacilityId();
		c.toFacilityId = f.getToFacilityId();
		if (f.getStateId() != null || f.getDistrictId() != null || f.getBlockId() != null) {
			// location of the requesting store; indents raised to the caller (ToUserID) are always
			// kept. Locations outside the caller's scope return nothing (scope still applies)
			c.locationFromIn = lookup.findFacilityIdsByLocation(f.getStateId(), f.getDistrictId(),
					f.getBlockId());
		}
		c.indentType = IndentServiceImpl.normalizeIndentTypeOrNull(f.getIndentType());
		c.statuses = IndentServiceImpl.parseStatuses(f.getStatus(), IndentServiceImpl.NON_DRAFT_STATUSES);
		c.dateFrom = IndentServiceImpl.parseDate(f.getFromDate(), "fromDate");
		c.dateTo = IndentServiceImpl.parseDate(f.getToDate(), "toDate");
		if (c.dateFrom == null || c.dateTo == null) {
			throw IndentException.badRequest("fromDate and toDate are mandatory");
		}
		IndentServiceImpl.checkRange(c.dateFrom, c.dateTo);
		if (ChronoUnit.DAYS.between(c.dateFrom.toLocalDate(), c.dateTo.toLocalDate()) > MAX_RANGE_DAYS) {
			throw IndentException.badRequest("fromDate and toDate can be at most 1 year apart");
		}
		c.search = f.getSearch();
		if (f.getMinPendingDays() != null && f.getMinPendingDays() >= 0) {
			c.pendingSince = Timestamp.valueOf(LocalDateTime.now().minusDays(f.getMinPendingDays()));
		}
		return c;
	}

	private static IndentRegisterDao.Sort sort(IndentListFilter f) {
		boolean asc = "asc".equalsIgnoreCase(f.getSortDir());
		String by = f.getSortBy() == null ? "indentDate" : f.getSortBy().trim();
		switch (by.toLowerCase(Locale.ROOT)) {
		case "pendingdays":
			return asc ? IndentRegisterDao.Sort.PENDING_ASC : IndentRegisterDao.Sort.PENDING_DESC;
		case "status":
			return asc ? IndentRegisterDao.Sort.STATUS_ASC : IndentRegisterDao.Sort.STATUS_DESC;
		case "indentdate":
			return asc ? IndentRegisterDao.Sort.INDENT_DATE_ASC : IndentRegisterDao.Sort.INDENT_DATE_DESC;
		default:
			throw IndentException.badRequest("sortBy must be indentDate, pendingDays or status");
		}
	}

	private Map<Integer, String[]> locations(List<Indent> indents) {
		Set<Integer> ids = new HashSet<>();
		indents.forEach(i -> ids.add(i.getFromFacilityId()));
		ids.remove(null);
		return lookup.findFacilityLocations(ids);
	}

	/* ================================================================== */
	/* Files */
	/* ================================================================== */

	private static String fileStamp(Date from, Date to) {
		String f = from.toString();
		String t = to.toString();
		return f.substring(0, 7).equals(t.substring(0, 7)) ? f.substring(0, 7) : f + "_to_" + t;
	}

	private static String fmt(SimpleDateFormat f, java.util.Date d) {
		return d == null ? "" : f.format(d);
	}

	private static String num(Integer v) {
		return v == null ? "" : String.valueOf(v);
	}

	private static byte[] xlsx(String[] headers, List<String[]> rows) {
		int[] numeric = { 14, 18, 19, 20 };
		try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Sheet sheet = wb.createSheet("Indent Register");
			CellStyle bold = wb.createCellStyle();
			Font font = wb.createFont();
			font.setBold(true);
			bold.setFont(font);
			Row h = sheet.createRow(0);
			for (int c = 0; c < headers.length; c++) {
				Cell cell = h.createCell(c);
				cell.setCellValue(headers[c]);
				cell.setCellStyle(bold);
			}
			for (int r = 0; r < rows.size(); r++) {
				Row row = sheet.createRow(r + 1);
				String[] v = rows.get(r);
				for (int c = 0; c < v.length; c++) {
					Cell cell = row.createCell(c);
					boolean isNum = false;
					for (int n : numeric) {
						isNum |= n == c;
					}
					if (isNum && v[c] != null && !v[c].isEmpty()) {
						cell.setCellValue(Double.parseDouble(v[c]));
					} else {
						cell.setCellValue(v[c] == null ? "" : v[c]);
					}
				}
			}
			sheet.createFreezePane(0, 1);
			for (int c = 0; c < headers.length; c++) {
				sheet.autoSizeColumn(c);
			}
			wb.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException("Unable to build Excel file", e);
		}
	}
}
