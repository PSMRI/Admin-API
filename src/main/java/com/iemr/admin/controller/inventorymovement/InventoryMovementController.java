package com.iemr.admin.controller.inventorymovement;

import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.data.inventorymovement.InventoryAudit;
import com.iemr.admin.data.inventorymovement.InventoryMovement;
import com.iemr.admin.model.inventorymovement.InventoryMovementRequest;
import com.iemr.admin.repo.assetmanagement.AssetUserMappingRepo;
import com.iemr.admin.repo.inventorymovement.InventoryAuditRepo;
import com.iemr.admin.service.indent.IndentAccess;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.inventorymovement.InventoryMovementRoles;
import com.iemr.admin.service.inventorymovement.InventoryMovementService;
import com.iemr.admin.utils.Constants;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.response.OutputResponse;
import com.iemr.admin.data.employeemaster.V_Userservicerolemapping;

import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/inventoryMovement")
public class InventoryMovementController {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

	@Autowired
	private InventoryMovementService inventoryMovementService;
	@Autowired
	private AssetUserMappingRepo assetUserMappingRepo;
	@Autowired
	private JwtUtil jwtUtil;
	@Autowired
	private InventoryAuditRepo inventoryAuditRepo;
	@Autowired
	private IndentAccess indentAccess;
	@Autowired
	private InventoryMovementRoles movementRoles;
	@Autowired
	private com.iemr.admin.service.stockmovement.StockSupport stockSupport;
	@Autowired
	private com.iemr.admin.service.inventoryaudit.InventoryAuditService auditService;

	@PostMapping(value = "/save", headers = "Authorization", produces = "application/json")
	public String save(@RequestBody InventoryMovementRequest request, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			Integer userId = resolveUserId(servletRequest);
			V_Userservicerolemapping mapping = resolveInventoryMapping(userId,
					request == null ? null : request.getUsrMappingId());
			validateMovementRole(mapping, request);
			InventoryMovement saved = inventoryMovementService.save(request, userId);
			response.setResponse(saved.toString());
		} catch (IndentException e) {
			// transfer against an indent rejected: { statusCode, errorMessage, status: "Failure", fieldErrors }
			return e.toResponseJson();
		} catch (IllegalArgumentException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to save inventory movement", e);
			response.setError(e);
		}
		return response.toString();
	}

	/**
	 * Cancel a TRANSFER that has not been received. Body: { "usrMappingId": 27, "reason": "…" }.
	 * Stock goes back to the sending store; an indent it was against is recalculated in
	 * the same transaction and its new status is returned as indentStatus.
	 */
	@PostMapping(value = "/cancel/{movementId}", headers = "Authorization", produces = "application/json")
	public String cancel(@PathVariable("movementId") Integer movementId,
			@RequestBody(required = false) java.util.Map<String, Object> body, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			Integer userId = resolveUserId(servletRequest);
			Integer usrMappingId = body == null || body.get("usrMappingId") == null ? null
					: Integer.valueOf(body.get("usrMappingId").toString());
			String reason = body == null || body.get("reason") == null ? null : body.get("reason").toString();
			V_Userservicerolemapping mapping = resolveInventoryMapping(userId, usrMappingId);
			if (!movementRoles.canTransfer(mapping.getRoleID(), mapping.getRoleName())) {
				throw new IllegalArgumentException("The role is not allowed to cancel a transfer");
			}
			Integer senderStore = indentAccess.resolveStore(userId, mapping.getuSRMappingID()).facilityId;
			InventoryMovement cancelled = inventoryMovementService.cancelTransfer(movementId, reason, userId,
					senderStore);
			response.setResponse(cancelled.toString());
		} catch (IndentException e) {
			return e.toResponseJson();
		} catch (IllegalArgumentException e) {
			response.setError(400, e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to cancel transfer", e);
			response.setError(e);
		}
		return response.toString();
	}

	@GetMapping(value = "/getByType", headers = "Authorization", produces = "application/json")
	public String getByType(@RequestParam String movementType,
			@RequestParam(required = false) Integer usrMappingId, HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			// S9.1: only movements of stores at the caller's location and below
			com.iemr.admin.service.stockmovement.StockContext ctx = stockSupport.context(servletRequest, usrMappingId,
					true);
			List<InventoryMovement> movements = inventoryMovementService.getByType(movementType).stream()
					.filter(m -> stockSupport.canSeeStore(ctx, m.getFromFacilityId())
							|| stockSupport.canSeeStore(ctx, m.getToFacilityId()))
					.toList();
			response.setResponse(movements.toString());
		} catch (com.iemr.admin.service.stockmovement.StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to get inventory movements", e);
			response.setError(e);
		}
		return response.toString();
	}

	@GetMapping(value = "/audit/getAll", headers = "Authorization", produces = "application/json")
	public String getAudit(HttpServletRequest servletRequest) {
		OutputResponse response = new OutputResponse();
		try {
			// S9.3: same viewers and location limit as GET /inventoryAudit/list
			com.iemr.admin.service.stockmovement.StockContext ctx = stockSupport.context(servletRequest, null, true);
			java.util.Map<String, String> filters = new java.util.HashMap<>();
			filters.put("pageSize", "500");
			response.setResponse(new com.google.gson.GsonBuilder().serializeNulls().create()
					.toJson(auditService.list(ctx, filters).get("rows")));
		} catch (com.iemr.admin.service.stockmovement.StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (Exception e) {
			logger.error("Unable to get inventory audit", e);
			response.setError(e);
		}
		return response.toString();
	}

	/** Role rules from InventoryMovementRoles (m_role IDs, or exact names until IDs are configured). */
	private void validateMovementRole(V_Userservicerolemapping mapping,
			InventoryMovementRequest request) {
		if (request == null) {
			throw new IllegalArgumentException("Inventory movement request is required");
		}
		Integer roleId = mapping.getRoleID();
		String roleName = mapping.getRoleName();
		String type = normalizeRole(request.getMovementType());
		if ("transfer".equals(type) && !movementRoles.canTransfer(roleId, roleName)) {
			throw new IllegalArgumentException("The role is not allowed to transfer inventory");
		}
		if ("receipt".equals(type) && !movementRoles.canReceive(roleId, roleName)) {
			throw new IllegalArgumentException("The role is not allowed to receive inventory");
		}
		if ("local_purchase".equals(type) && !movementRoles.canLocalPurchase(roleId, roleName)) {
			throw new IllegalArgumentException("The role is not allowed to enter local purchases");
		}
		if ("camp_issue".equals(type) && !movementRoles.canCampIssue(roleId, roleName)) {
			throw new IllegalArgumentException("Only the Block / TU Store User can issue to camps");
		}
	}

	private V_Userservicerolemapping resolveInventoryMapping(Integer userId, Integer mappingId) {
		List<V_Userservicerolemapping> mappings =
				assetUserMappingRepo.findActiveInventoryMappings(userId);
		if (mappingId != null) {
			mappings = mappings.stream()
					.filter(mapping -> mappingId.equals(mapping.getuSRMappingID()))
					.toList();
		} else if (mappings.size() > 1) {
			throw new IllegalArgumentException(
					"usrMappingId is required when the user has multiple Inventory mappings");
		}
		if (mappings.isEmpty()) {
			throw new IllegalArgumentException("No active Inventory work-location mapping was found");
		}
		return mappings.get(0);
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

	private String normalizeRole(String roleName) {
		return roleName == null ? "" : roleName.trim().toLowerCase(Locale.ROOT);
	}
}
