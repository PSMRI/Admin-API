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

import com.iemr.admin.model.indent.IndentListFilter;

/** Indent Register report (own level and below) and its export. */
public interface IndentRegisterService {

	/** 20. Paginated register with summary counts. */
	String getRegister(Integer userId, IndentListFilter filter);

	/** 21. One row per indent line, xlsx or pdf. */
	ExportFile exportRegister(Integer userId, IndentListFilter filter, String format);

	final class ExportFile {
		public final byte[] content;
		public final String fileName;
		public final String contentType;

		public ExportFile(byte[] content, String fileName, String contentType) {
			this.content = content;
			this.fileName = fileName;
			this.contentType = contentType;
		}
	}
}
