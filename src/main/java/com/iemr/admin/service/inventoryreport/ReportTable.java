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
package com.iemr.admin.service.inventoryreport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import com.iemr.admin.service.indent.SimplePdfWriter;

/**
 * E10: one report = title + columns + rows. The same table is returned as JSON (paged) and
 * exported to Excel or PDF. Price columns are dropped for users who may not see price (S9.2).
 */
public class ReportTable {

	/** One column: key in the row map, label in the header, width in the PDF, price or not. */
	public static class Column {
		public final String key;
		public final String label;
		public final int width;
		public final boolean price;

		public Column(String key, String label, int width, boolean price) {
			this.key = key;
			this.label = label;
			this.width = width;
			this.price = price;
		}
	}

	public final String name;
	public final String title;
	public final List<Column> columns = new ArrayList<>();
	public final List<Map<String, Object>> rows = new ArrayList<>();
	public final Map<String, Object> filters = new LinkedHashMap<>();
	public final Map<String, Object> summary = new LinkedHashMap<>();

	public ReportTable(String name, String title) {
		this.name = name;
		this.title = title;
	}

	public ReportTable col(String key, String label, int width) {
		columns.add(new Column(key, label, width, false));
		return this;
	}

	public ReportTable price(String key, String label, int width) {
		columns.add(new Column(key, label, width, true));
		return this;
	}

	/** Removes price columns and values when the user may not see price. */
	public ReportTable applyPrice(boolean canViewPrice) {
		if (canViewPrice) {
			return this;
		}
		List<String> drop = new ArrayList<>();
		columns.removeIf(c -> {
			if (c.price) {
				drop.add(c.key);
			}
			return c.price;
		});
		for (Map<String, Object> r : rows) {
			drop.forEach(r::remove);
		}
		return this;
	}

	/** JSON body: columns, the asked page of rows, totals. */
	public Map<String, Object> page(int pageNo, int pageSize) {
		int from = Math.min(rows.size(), (pageNo - 1) * pageSize);
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("report", name);
		m.put("title", title);
		m.put("filters", filters);
		List<Map<String, Object>> cols = new ArrayList<>();
		for (Column c : columns) {
			Map<String, Object> x = new LinkedHashMap<>();
			x.put("key", c.key);
			x.put("label", c.label);
			cols.add(x);
		}
		m.put("columns", cols);
		if (!summary.isEmpty()) {
			m.put("summary", summary);
		}
		m.put("pageNo", pageNo);
		m.put("pageSize", pageSize);
		m.put("totalRecords", rows.size());
		m.put("rows", rows.subList(from, Math.min(rows.size(), from + pageSize)));
		return m;
	}

	public byte[] xlsx() {
		try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Sheet sheet = wb.createSheet(title.length() > 31 ? title.substring(0, 31) : title);
			CellStyle bold = wb.createCellStyle();
			Font font = wb.createFont();
			font.setBold(true);
			bold.setFont(font);
			Row t = sheet.createRow(0);
			Cell tc = t.createCell(0);
			tc.setCellValue(title + (filters.isEmpty() ? "" : " - " + filterText()));
			tc.setCellStyle(bold);
			Row h = sheet.createRow(2);
			for (int c = 0; c < columns.size(); c++) {
				Cell cell = h.createCell(c);
				cell.setCellValue(columns.get(c).label);
				cell.setCellStyle(bold);
			}
			for (int r = 0; r < rows.size(); r++) {
				Row row = sheet.createRow(r + 3);
				Map<String, Object> v = rows.get(r);
				for (int c = 0; c < columns.size(); c++) {
					Object o = v.get(columns.get(c).key);
					Cell cell = row.createCell(c);
					if (o instanceof Number) {
						cell.setCellValue(((Number) o).doubleValue());
					} else if (o instanceof Boolean) {
						cell.setCellValue(((Boolean) o) ? "Yes" : "No");
					} else {
						cell.setCellValue(o == null ? "" : o.toString());
					}
				}
			}
			for (int c = 0; c < columns.size(); c++) {
				sheet.setColumnWidth(c, Math.min(60, Math.max(8, columns.get(c).width)) * 256);
			}
			wb.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException("Could not build the Excel file", e);
		}
	}

	public byte[] pdf() {
		String[] headers = new String[columns.size()];
		int[] widths = new int[columns.size()];
		for (int c = 0; c < columns.size(); c++) {
			headers[c] = columns.get(c).label;
			widths[c] = columns.get(c).width;
		}
		List<String[]> lines = new ArrayList<>();
		for (Map<String, Object> r : rows) {
			String[] l = new String[columns.size()];
			for (int c = 0; c < columns.size(); c++) {
				Object o = r.get(columns.get(c).key);
				l[c] = o == null ? "" : o instanceof Boolean ? (((Boolean) o) ? "Yes" : "No") : o.toString();
			}
			lines.add(l);
		}
		return SimplePdfWriter.table(title + (filters.isEmpty() ? "" : " - " + filterText()) + " - " + rows.size()
				+ " row(s)", headers, widths, lines);
	}

	private String filterText() {
		StringBuilder sb = new StringBuilder();
		filters.forEach((k, v) -> {
			if (v != null && !v.toString().isBlank()) {
				sb.append(sb.length() == 0 ? "" : ", ").append(k).append(": ").append(v);
			}
		});
		return sb.toString();
	}
}
