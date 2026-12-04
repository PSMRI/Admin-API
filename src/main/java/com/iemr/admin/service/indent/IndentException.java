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

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.iemr.admin.model.indent.IndentFieldError;
import com.iemr.admin.utils.mapper.OutputMapper;

/** Business-rule failure in the Indent module, carrying the API status code. */
public class IndentException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public static final int BAD_REQUEST = 400;
	public static final int UNAUTHORIZED = 401;
	public static final int FORBIDDEN = 403;
	public static final int NOT_FOUND = 404;

	private final int statusCode;

	private final List<IndentFieldError> fieldErrors;

	public IndentException(int statusCode, String message) {
		this(statusCode, message, null);
	}

	public IndentException(int statusCode, String message, List<IndentFieldError> fieldErrors) {
		super(message);
		this.statusCode = statusCode;
		this.fieldErrors = fieldErrors == null ? new ArrayList<>() : fieldErrors;
	}

	/** 400 with one entry per problem; message "N lines have errors" or the single message. */
	public static IndentException validation(List<IndentFieldError> errors) {
		long lines = errors.stream().filter(e -> e.getLineIndex() != null || e.getIndentItemId() != null)
				.map(e -> e.getLineIndex() != null ? "L" + e.getLineIndex() : "I" + e.getIndentItemId()).distinct()
				.count();
		String msg = errors.size() == 1 ? errors.get(0).getMessage()
				: lines > 0 ? lines + (lines == 1 ? " line has errors" : " lines have errors")
						: errors.get(0).getMessage();
		return new IndentException(BAD_REQUEST, msg, errors);
	}

	public List<IndentFieldError> getFieldErrors() {
		return fieldErrors;
	}

	public static IndentException badRequest(String message) {
		return new IndentException(BAD_REQUEST, message);
	}

	public static IndentException forbidden(String message) {
		return new IndentException(FORBIDDEN, message);
	}

	public static IndentException notFound(String message) {
		return new IndentException(NOT_FOUND, message);
	}

	public int getStatusCode() {
		return statusCode;
	}

	/**
	 * Standard AMRIT wrapper for a failure, plus fieldErrors when present:
	 * { data: null, statusCode, errorMessage, status: "Failure", fieldErrors: [...] }.
	 */
	public String toResponseJson() {
		JsonObject o = new JsonObject();
		o.add("data", JsonNull.INSTANCE);
		o.addProperty("statusCode", statusCode);
		o.addProperty("errorMessage", getMessage());
		o.addProperty("status", "Failure");
		if (!fieldErrors.isEmpty()) {
			o.add("fieldErrors", OutputMapper.gson().toJsonTree(fieldErrors));
		}
		return o.toString();
	}
}
