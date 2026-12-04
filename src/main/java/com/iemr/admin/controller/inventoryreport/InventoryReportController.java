package com.iemr.admin.controller.inventoryreport;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.data.employeemaster.V_Userservicerolemapping;
import com.iemr.admin.data.stockentry.ItemStockEntry;
import com.iemr.admin.repo.assetmanagement.AssetUserMappingRepo;
import com.iemr.admin.repo.stockEntry.ItemStockEntryRepo;
import com.iemr.admin.utils.Constants;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.response.OutputResponse;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/inventoryReport")
public class InventoryReportController {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Autowired
	private AssetUserMappingRepo assetUserMappingRepo;
	@Autowired
	private JwtUtil jwtUtil;
	@Autowired
	private ItemStockEntryRepo itemStockEntryRepo;

	@GetMapping(value = "/stockLedger", headers = "Authorization", produces = "application/json")
	public String stockLedger(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer itemId, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			Integer facilityId = resolveFacilityId(servletRequest, usrMappingId);
			List<ItemStockEntry> ledger;
			if (itemId == null) {
				ledger = itemStockEntryRepo.findByFacilityIDAndDeletedFalse(facilityId);
			} else {
				ledger = itemStockEntryRepo.findByFacilityIDAndItemIDAndDeleted(
						facilityId, itemId, false);
			}
			response.setResponse(ledger.toString());
		} catch (Exception e) {
			logger.error("Unable to get inventory stock ledger", e);
			response.setError(e);
		}
		return response.toString();
	}

	@GetMapping(value = "/openingClosing", headers = "Authorization", produces = "application/json")
	public String openingClosing(@RequestParam(required = false) Integer usrMappingId,
			HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			Integer facilityId = resolveFacilityId(servletRequest, usrMappingId);
			List<ItemStockEntry> stocks = itemStockEntryRepo.findByFacilityIDAndDeletedFalse(facilityId);
			Map<Integer, Integer> closingByItem = new LinkedHashMap<>();
			for (ItemStockEntry stock : stocks) {
				closingByItem.merge(stock.getItemID(),
						stock.getQuantityInHand() == null ? 0 : stock.getQuantityInHand(), Integer::sum);
			}
			LocalDate monthStart = LocalDate.now().withDayOfMonth(1);
			List<Map<String, Object>> rows = new ArrayList<>();
			for (Map.Entry<Integer, Integer> entry : closingByItem.entrySet()) {
				Map<String, Object> row = new LinkedHashMap<>();
				row.put("month", monthStart);
				row.put("facilityId", facilityId);
				row.put("itemId", entry.getKey());
				row.put("opening", 0);
				row.put("closing", entry.getValue());
				rows.add(row);
			}
			response.setResponse(rows.toString());
		} catch (Exception e) {
			logger.error("Unable to get opening and closing report", e);
			response.setError(e);
		}
		return response.toString();
	}

	@GetMapping(value = "/threshold", headers = "Authorization", produces = "application/json")
	public String threshold(@RequestParam(required = false) Integer usrMappingId,
			HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			Integer facilityId = resolveFacilityId(servletRequest, usrMappingId);
			List<ItemStockEntry> stocks = itemStockEntryRepo.findByFacilityIDAndDeletedFalse(facilityId);
			List<Map<String, Object>> rows = new ArrayList<>();
			for (ItemStockEntry stock : stocks) {
				int quantity = stock.getQuantityInHand() == null ? 0 : stock.getQuantityInHand();
				if (quantity <= 0) {
					Map<String, Object> row = new LinkedHashMap<>();
					row.put("facilityId", facilityId);
					row.put("itemId", stock.getItemID());
					row.put("currentStock", quantity);
					row.put("thresholdMin", 0);
					rows.add(row);
				}
			}
			response.setResponse(rows.toString());
		} catch (Exception e) {
			logger.error("Unable to get threshold report", e);
			response.setError(e);
		}
		return response.toString();
	}

	private Integer resolveFacilityId(HttpServletRequest request, Integer requestedMappingId) {
		Integer userId = resolveUserId(request);
		List<V_Userservicerolemapping> mappings =
				assetUserMappingRepo.findActiveInventoryMappings(userId);
		if (requestedMappingId != null) {
			mappings = mappings.stream()
					.filter(mapping -> requestedMappingId.equals(mapping.getuSRMappingID()))
					.toList();
		} else if (mappings.size() > 1) {
			throw new IllegalArgumentException(
					"usrMappingId is required when the user has multiple Inventory mappings");
		}
		if (mappings.isEmpty()) {
			throw new IllegalArgumentException("No active Inventory work-location mapping was found");
		}
		try {
			return Integer.valueOf(mappings.get(0).getWorkingLocationID());
		} catch (NumberFormatException | NullPointerException e) {
			throw new IllegalArgumentException("The active Inventory store is invalid");
		}
	}

	private Integer resolveUserId(HttpServletRequest request) {
		String jwtToken = request.getHeader(Constants.JWT_TOKEN);
		if (jwtToken == null && request.getCookies() != null) {
			for (Cookie cookie : request.getCookies()) {
				if (Constants.JWT_TOKEN.equalsIgnoreCase(cookie.getName())) {
					jwtToken = cookie.getValue();
					break;
				}
			}
		}
		Claims claims = jwtToken == null ? null : jwtUtil.validateToken(jwtToken);
		Object userIdClaim = claims == null ? null : claims.get("userId");
		if (userIdClaim == null) {
			throw new IllegalArgumentException("Authenticated user could not be identified");
		}
		try {
			return Integer.valueOf(userIdClaim.toString());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("Authenticated user ID is invalid");
		}
	}

	@SuppressWarnings("unused")
	private String normalizeRole(String roleName) {
		return roleName == null ? "" : roleName.trim().toLowerCase(Locale.ROOT);
	}
}
