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
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal dependency-free PDF writer for tabular reports: A4 landscape,
 * built-in Courier font, fixed-width columns, automatic page breaks with the
 * header repeated on every page.
 */
public final class SimplePdfWriter {

	private static final int PAGE_W = 842;
	private static final int PAGE_H = 595;
	private static final int MARGIN = 28;
	private static final float FONT_SIZE = 6.5f;
	private static final float LEADING = 9f;
	/** Courier glyph width is 0.6 em. */
	private static final float CHAR_W = FONT_SIZE * 0.6f;

	private SimplePdfWriter() {
	}

	/**
	 * @param title   printed on top of every page
	 * @param headers column headers
	 * @param widths  column widths in characters
	 * @param rows    cell values (null = blank)
	 */
	public static byte[] table(String title, String[] headers, int[] widths, List<String[]> rows) {
		int maxChars = (int) ((PAGE_W - 2 * MARGIN) / CHAR_W);
		int linesPerPage = (int) ((PAGE_H - 2 * MARGIN - 3 * LEADING) / LEADING) - 2;

		String headerLine = fit(line(headers, widths), maxChars);
		String rule = fit("-".repeat(headerLine.length()), maxChars);
		List<String> body = new ArrayList<>();
		for (String[] r : rows) {
			body.add(fit(line(r, widths), maxChars));
		}
		if (body.isEmpty()) {
			body.add("No records");
		}

		List<String> pages = new ArrayList<>();
		int total = (body.size() + linesPerPage - 1) / linesPerPage;
		for (int p = 0; p < total; p++) {
			StringBuilder c = new StringBuilder();
			c.append("BT /F1 ").append(FONT_SIZE + 3).append(" Tf ").append(MARGIN).append(' ')
					.append(PAGE_H - MARGIN).append(" Td (").append(esc(fit(title, maxChars - 20))).append(") Tj ET\n");
			c.append("BT /F1 ").append(FONT_SIZE).append(" Tf ").append(LEADING).append(" TL ").append(MARGIN)
					.append(' ').append(PAGE_H - MARGIN - 2 * LEADING).append(" Td\n");
			c.append('(').append(esc(headerLine)).append(") Tj T*\n");
			c.append('(').append(esc(rule)).append(") Tj T*\n");
			for (int i = p * linesPerPage; i < Math.min(body.size(), (p + 1) * linesPerPage); i++) {
				c.append('(').append(esc(body.get(i))).append(") Tj T*\n");
			}
			c.append("ET\n");
			c.append("BT /F1 ").append(FONT_SIZE).append(" Tf ").append(PAGE_W - MARGIN - 70).append(' ')
					.append(MARGIN / 2).append(" Td (Page ").append(p + 1).append(" of ").append(total)
					.append(") Tj ET\n");
			pages.add(c.toString());
		}
		return build(pages);
	}

	private static byte[] build(List<String> pageContents) {
		int n = pageContents.size();
		// objects: 1 catalog, 2 pages, 3 font, then (page, content) pairs
		List<String> objs = new ArrayList<>();
		StringBuilder kids = new StringBuilder();
		for (int i = 0; i < n; i++) {
			kids.append(4 + 2 * i).append(" 0 R ");
		}
		objs.add("<< /Type /Catalog /Pages 2 0 R >>");
		objs.add("<< /Type /Pages /Kids [" + kids + "] /Count " + n + " >>");
		objs.add("<< /Type /Font /Subtype /Type1 /BaseFont /Courier /Encoding /WinAnsiEncoding >>");
		for (int i = 0; i < n; i++) {
			objs.add("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + PAGE_W + " " + PAGE_H + "] "
					+ "/Resources << /Font << /F1 3 0 R >> >> /Contents " + (5 + 2 * i) + " 0 R >>");
			byte[] content = pageContents.get(i).getBytes(StandardCharsets.ISO_8859_1);
			objs.add("<< /Length " + content.length + " >>\nstream\n" + pageContents.get(i) + "endstream");
		}

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		List<Integer> offsets = new ArrayList<>();
		write(out, "%PDF-1.4\n");
		for (int i = 0; i < objs.size(); i++) {
			offsets.add(out.size());
			write(out, (i + 1) + " 0 obj\n" + objs.get(i) + "\nendobj\n");
		}
		int xref = out.size();
		StringBuilder x = new StringBuilder("xref\n0 " + (objs.size() + 1) + "\n0000000000 65535 f \n");
		for (int off : offsets) {
			x.append(String.format("%010d 00000 n \n", off));
		}
		x.append("trailer\n<< /Size ").append(objs.size() + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref)
				.append("\n%%EOF\n");
		write(out, x.toString());
		return out.toByteArray();
	}

	private static void write(ByteArrayOutputStream out, String s) {
		byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
		out.write(b, 0, b.length);
	}

	private static String line(String[] cells, int[] widths) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < widths.length; i++) {
			String v = i < cells.length && cells[i] != null ? cells[i] : "";
			v = v.replaceAll("\\s+", " ");
			if (v.length() > widths[i]) {
				v = v.substring(0, Math.max(widths[i] - 1, 0)) + "~";
			}
			sb.append(String.format("%-" + widths[i] + "s", v));
			if (i < widths.length - 1) {
				sb.append(' ');
			}
		}
		return sb.toString();
	}

	private static String fit(String s, int max) {
		return s.length() <= max ? s : s.substring(0, max);
	}

	private static String esc(String s) {
		StringBuilder sb = new StringBuilder();
		for (char ch : s.toCharArray()) {
			if (ch == '(' || ch == ')' || ch == '\\') {
				sb.append('\\').append(ch);
			} else if (ch < 32 || ch > 255) {
				sb.append('?');
			} else {
				sb.append(ch);
			}
		}
		return sb.toString();
	}
}
