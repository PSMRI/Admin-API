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
package com.iemr.admin.service.stockmovement;

/**
 * Business / validation error of the Stock Movement API. The controller returns
 * {@link #getStatusCode()} with the message as errorMessage, which the UI shows as is.
 */
public class StockException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	/** Validation / business-rule failure (BRD: statusCode 5000 + readable message). */
	public static final int VALIDATION = 5000;
	/** Session expired or no user in the token. */
	public static final int UNAUTHORIZED = 5002;
	/** Role / store not allowed for this action. */
	public static final int FORBIDDEN = 403;

	private final int statusCode;

	public StockException(int statusCode, String message) {
		super(message);
		this.statusCode = statusCode;
	}

	public static StockException invalid(String message) {
		return new StockException(VALIDATION, message);
	}

	public static StockException forbidden(String message) {
		return new StockException(FORBIDDEN, message);
	}

	public int getStatusCode() {
		return statusCode;
	}
}
