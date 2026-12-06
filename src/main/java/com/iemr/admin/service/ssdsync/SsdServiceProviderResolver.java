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
package com.iemr.admin.service.ssdsync;

import java.util.List;

import org.springframework.stereotype.Component;

import com.iemr.admin.data.employeemaster.M_User1;
import com.iemr.admin.repo.ssdsync.SsdUserLookupRepo;

/**
 * ServiceProviderID for users created by SSD sync. The one sent by the UI (session
 * service_providerID) is used when it exists in m_ServiceProvider; otherwise the
 * logged-in admin's own m_User.ServiceProviderID.
 */
@Component
public class SsdServiceProviderResolver {

	private final SsdUserLookupRepo userLookup;

	public SsdServiceProviderResolver(SsdUserLookupRepo userLookup) {
		this.userLookup = userLookup;
	}

	/** Result: the id to use, or why none could be found. */
	public static final class Resolved {
		public final Integer id;
		public final String error;

		Resolved(Integer id, String error) {
			this.id = id;
			this.error = error;
		}
	}

	public Resolved resolve(Integer requested, String actor) {
		if (requested != null && userLookup.countServiceProviders(requested) > 0) {
			return new Resolved(requested, null);
		}
		Integer own = null;
		if (actor != null && !actor.isBlank()) {
			List<M_User1> admins = userLookup.findActiveByUserNames(List.of(actor.trim()));
			own = admins.isEmpty() ? null : admins.get(0).getServiceProviderID();
		}
		if (own != null && userLookup.countServiceProviders(own) > 0) {
			return new Resolved(own, null);
		}
		return new Resolved(null, "Service provider " + (requested == null ? "(none)" : requested)
				+ " is not in m_ServiceProvider and the logged-in user " + (actor == null ? "" : actor + " ")
				+ "has no valid service provider; log in again with a provider admin");
	}
}
