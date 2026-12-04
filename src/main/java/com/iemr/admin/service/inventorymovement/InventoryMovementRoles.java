package com.iemr.admin.service.inventorymovement;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.iemr.admin.service.indent.IndentAccess;
import com.iemr.admin.service.indent.IndentAccess.RoleSet;

import jakarta.annotation.PostConstruct;

/**
 * Who may do which inventory movement. Same mechanism as the indent APIs:
 * m_role.RoleID lists when configured, otherwise exact role names
 * (case-insensitive). TRANSFER and transfer cancel use the indent approver list
 * (inventory.indent.approver-role-ids / -roles), so the two can never disagree.
 */
@Component
public class InventoryMovementRoles {

	@Value("${inventory.movement.receipt-role-ids:}")
	private String receiptIds;
	@Value("${inventory.movement.receipt-roles:State Store Manager,District Store Manager,Block / TU Store User}")
	private String receiptNames;

	@Value("${inventory.movement.local-purchase-role-ids:}")
	private String localPurchaseIds;
	@Value("${inventory.movement.local-purchase-roles:District Store Manager,Block / TU Store User}")
	private String localPurchaseNames;

	@Value("${inventory.movement.camp-issue-role-ids:}")
	private String campIssueIds;
	@Value("${inventory.movement.camp-issue-roles:Block / TU Store User}")
	private String campIssueNames;

	@Value("${inventory.movement.audit-role-ids:}")
	private String auditIds;
	@Value("${inventory.movement.audit-roles:Super Admin,Inventory Super Admin,National Admin,State Admin,District Admin}")
	private String auditNames;

	private final IndentAccess indentAccess;

	private RoleSet receipt;
	private RoleSet localPurchase;
	private RoleSet campIssue;
	private RoleSet audit;

	public InventoryMovementRoles(IndentAccess indentAccess) {
		this.indentAccess = indentAccess;
	}

	@PostConstruct
	void init() {
		receipt = new RoleSet(receiptIds, receiptNames);
		localPurchase = new RoleSet(localPurchaseIds, localPurchaseNames);
		campIssue = new RoleSet(campIssueIds, campIssueNames);
		audit = new RoleSet(auditIds, auditNames);
	}

	/** TRANSFER save and cancel: District / State / National Store Manager. */
	public boolean canTransfer(Integer roleId, String roleName) {
		return indentAccess.isApprover(roleId, roleName);
	}

	public boolean canReceive(Integer roleId, String roleName) {
		return receipt.contains(roleId, roleName);
	}

	public boolean canLocalPurchase(Integer roleId, String roleName) {
		return localPurchase.contains(roleId, roleName);
	}

	public boolean canCampIssue(Integer roleId, String roleName) {
		return campIssue.contains(roleId, roleName);
	}

	public boolean canViewAudit(Integer roleId, String roleName) {
		return audit.contains(roleId, roleName);
	}
}
