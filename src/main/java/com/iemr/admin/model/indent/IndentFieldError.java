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
package com.iemr.admin.model.indent;

import com.google.gson.annotations.Expose;

import lombok.Data;

/**
 * One validation problem, so the UI can mark the exact row. lineIndex is the
 * 0-based position of the line in the request (null for header errors);
 * indentItemId is used instead by the approver action API.
 */
@Data
public class IndentFieldError {

	@Expose
	private Integer lineIndex;

	@Expose
	private Integer indentItemId;

	@Expose
	private Integer itemId;

	@Expose
	private Integer assetCategoryId;

	@Expose
	private String field;

	@Expose
	private String message;

	public static IndentFieldError header(String field, String message) {
		IndentFieldError e = new IndentFieldError();
		e.field = field;
		e.message = message;
		return e;
	}

	public static IndentFieldError line(Integer lineIndex, Integer itemId, Integer assetCategoryId, String field,
			String message) {
		IndentFieldError e = new IndentFieldError();
		e.lineIndex = lineIndex;
		e.itemId = itemId;
		e.assetCategoryId = assetCategoryId;
		e.field = field;
		e.message = message;
		return e;
	}

	public static IndentFieldError indentLine(Integer indentItemId, String field, String message) {
		IndentFieldError e = new IndentFieldError();
		e.indentItemId = indentItemId;
		e.field = field;
		e.message = message;
		return e;
	}
}
