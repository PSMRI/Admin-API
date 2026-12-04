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

import org.springframework.stereotype.Component;

import com.iemr.admin.utils.CookieUtil;
import com.iemr.admin.utils.JwtUtil;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;

/** Reads the logged-in userId from the Jwttoken cookie (or Jwttoken header). */
@Component
public class IndentUserResolver {

	private final JwtUtil jwtUtil;

	public IndentUserResolver(JwtUtil jwtUtil) {
		this.jwtUtil = jwtUtil;
	}

	public Integer userId(HttpServletRequest request) {
		String token = CookieUtil.getJwtTokenFromCookie(request);
		if (token == null || token.isBlank()) {
			token = request.getHeader("Jwttoken");
		}
		if (token == null || token.isBlank()) {
			throw new IndentException(IndentException.UNAUTHORIZED, "Jwttoken is missing");
		}
		Claims claims = jwtUtil.validateToken(token);
		if (claims == null) {
			throw new IndentException(IndentException.UNAUTHORIZED, "Invalid or expired Jwttoken");
		}
		Object userId = claims.get("userId");
		if (userId == null) {
			throw new IndentException(IndentException.UNAUTHORIZED, "userId is missing in Jwttoken");
		}
		try {
			return Integer.valueOf(userId.toString());
		} catch (NumberFormatException e) {
			throw new IndentException(IndentException.UNAUTHORIZED, "Invalid userId in Jwttoken");
		}
	}
}
