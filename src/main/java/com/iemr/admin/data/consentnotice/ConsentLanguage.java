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
package com.iemr.admin.data.consentnotice;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Data;

/**
 * A language a project can choose for its consent messages ({@code db_identity.cm_language}, AMRIT-DB V46): English
 * and the 22 scheduled languages. Read only here; English and Hindi are mandatory in every project.
 */
@Entity
@Immutable
@Table(name = "cm_language", catalog = "db_identity")
@Data
public class ConsentLanguage {

	@Id
	@Column(name = "LanguageID")
	private Long languageId;

	@Column(name = "LanguageCode")
	private String languageCode;

	@Column(name = "LanguageName")
	private String languageName;

	@Column(name = "NativeName")
	private String nativeName;

	@Column(name = "Script")
	private String script;

	@Column(name = "TextDirection")
	private String textDirection;

	@Column(name = "IsMandatory")
	private Boolean mandatory;

	@Column(name = "DisplayRank")
	private Integer displayRank;

	@Column(name = "IsActive")
	private Boolean active;

	@Column(name = "Deleted")
	private Boolean deleted;
}
