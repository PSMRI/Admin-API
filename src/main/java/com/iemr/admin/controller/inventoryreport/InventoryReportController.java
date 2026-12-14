package com.iemr.admin.controller.inventoryreport;

import java.sql.Date;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.iemr.admin.service.indent.IndentException;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockReportService;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;

/**
 * S9.4: stock reports built from the stock ledger (t_stock_ledger). S9.1: for the caller's store
 * or, with facilityID, a store below it. S9.2: unit cost only for price roles.
 */
@RestController
@RequestMapping("/inventoryReport")
public class InventoryReportController {

	private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());
	private static final Gson GSON = new GsonBuilder().serializeNulls().create();

	private final StockSupport support;
	private final StockReportService reports;

	public InventoryReportController(StockSupport support, StockReportService reports) {
		this.support = support;
		this.reports = reports;
	}

	@Operation(summary = "Stock ledger of a store with running balance per item (newest first)")
	@GetMapping(value = "/stockLedger", headers = "Authorization", produces = "application/json")
	public String stockLedger(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer facilityID, @RequestParam(required = false) Integer itemId,
			@RequestParam(required = false) String fromDate, @RequestParam(required = false) String toDate,
			@RequestParam(required = false) Integer pageNo, @RequestParam(required = false) Integer pageSize,
			HttpServletRequest request) {
		return run(request, usrMappingId, ctx -> reports.stockLedger(ctx, facilityID, itemId, date(fromDate, "fromDate"),
				date(toDate, "toDate"), pageNo == null ? 1 : Math.max(1, pageNo),
				pageSize == null ? 50 : Math.min(500, Math.max(1, pageSize))));
	}

	@Operation(summary = "Opening and closing stock per item for a month (yyyy-MM, default this month)")
	@GetMapping(value = "/openingClosing", headers = "Authorization", produces = "application/json")
	public String openingClosing(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer facilityID, @RequestParam(required = false) String month,
			@RequestParam(required = false) String itemClass, HttpServletRequest request) {
		return run(request, usrMappingId, ctx -> reports.openingClosing(ctx, facilityID, month, itemClass));
	}

	@Operation(summary = "Items at or below their threshold, or out of stock")
	@GetMapping(value = "/threshold", headers = "Authorization", produces = "application/json")
	public String threshold(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer facilityID, HttpServletRequest request) {
		return run(request, usrMappingId, ctx -> reports.threshold(ctx, facilityID));
	}

	@Operation(summary = "Forecast: average monthly consumption, months of stock and quantity required")
	@GetMapping(value = "/forecast", headers = "Authorization", produces = "application/json")
	public String forecast(@RequestParam(required = false) Integer usrMappingId,
			@RequestParam(required = false) Integer facilityID, @RequestParam(required = false) Integer months,
			@RequestParam(required = false) Integer coverMonths, HttpServletRequest request) {
		return run(request, usrMappingId, ctx -> reports.forecast(ctx, facilityID, months, coverMonths));
	}

	private String run(HttpServletRequest request, Integer usrMappingId, Function<StockContext, Object> action) {
		OutputResponse response = new OutputResponse();
		try {
			StockContext ctx = support.context(request, usrMappingId, true);
			response.setResponse(GSON.toJson(action.apply(ctx)));
		} catch (StockException e) {
			response.setError(e.getStatusCode(), e.getMessage());
		} catch (IndentException e) {
			response.setError(e.getStatusCode() == IndentException.UNAUTHORIZED ? StockException.UNAUTHORIZED
					: StockException.FORBIDDEN, e.getMessage());
		} catch (Exception e) {
			logger.error("Inventory report failed: " + e.getMessage(), e);
			response.setError(e);
		}
		return response.toString();
	}

	private static Date date(String v, String key) {
		if (v == null || v.isBlank()) {
			return null;
		}
		try {
			return Date.valueOf(v.trim());
		} catch (IllegalArgumentException e) {
			throw StockException.invalid(key + " must be yyyy-MM-dd");
		}
	}
}
