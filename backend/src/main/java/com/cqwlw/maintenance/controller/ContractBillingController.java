package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.MultiRoleGate;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.service.BillingScopeService;
import com.cqwlw.maintenance.service.ContractBillingService;
import com.cqwlw.maintenance.service.IdempotencyService;
import com.cqwlw.maintenance.util.AmountMask;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
public class ContractBillingController {

    private final ContractBillingService billingService;
    private final BillingScopeService scopeService;
    private final IdempotencyService idempotencyService;

    public ContractBillingController(ContractBillingService billingService, BillingScopeService scopeService,
                                     IdempotencyService idempotencyService) {
        this.billingService = billingService;
        this.scopeService = scopeService;
        this.idempotencyService = idempotencyService;
    }

    private Set<String> visibleContracts(HttpServletRequest req) {
        return scopeService.visibleContractIds(actor(req), MultiRoleGate.roles(req));
    }

    private void requireScope(HttpServletRequest req, String contractId) {
        Set<String> ids = visibleContracts(req);
        if (ids != null && !ids.contains(contractId)) {
            throw new BizException(1403, "无权限访问该合同");
        }
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_BILLING_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/contracts/{id}/billing-plan")
    public ApiResponse<Map<String, Object>> plan(@PathVariable String id, HttpServletRequest req) {
        boolean full = requireRead(req);
        requireScope(req, id);
        Map<String, Object> data = billingService.listPlan(id);
        maskPlans(data, full);
        return ApiResponse.ok(data);
    }

    @RequirePerm(PermissionMatrix.CONTRACT_BILLING_EDIT)
    @PostMapping("/contracts/{id}/billing-plan")
    public ApiResponse<Map<String, Object>> generatePlan(@PathVariable String id,
                                                         @RequestBody(required = false) Map<String, Object> body,
                                                         @RequestHeader(value = "X-Idempotency-Key", required = false) String idemKey,
                                                         HttpServletRequest req) {
        boolean full = requireWrite(req);
        requireScope(req, id);
        Map<String, Object> data = idempotencyService.executeDb(idemKey, body == null ? Map.of("contractId", id) : body,
                req, () -> billingService.generatePlan(id, body, actor(req)));
        maskPlans(data, full);
        return ApiResponse.ok(data);
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_BILLING_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/contracts/{id}/ledger")
    public ApiResponse<Map<String, Object>> ledger(@PathVariable String id, HttpServletRequest req) {
        boolean full = requireRead(req);
        requireScope(req, id);
        Map<String, Object> data = billingService.ledger(id);
        AmountMask.mask(data, full, "receivable", "received", "unapplied");
        maskPlans(data, full);
        for (Map<String, Object> receipt : receipts(data)) {
            AmountMask.mask(receipt, full, "amount", "unapplied");
            AmountMask.maskList(applies(receipt), full, "amount");
        }
        return ApiResponse.ok(data);
    }

    @RequirePerm(PermissionMatrix.CONTRACT_BILLING_EDIT)
    @PostMapping("/contracts/{id}/receipts")
    public ApiResponse<Map<String, Object>> addReceipt(@PathVariable String id,
                                                       @RequestBody(required = false) Map<String, Object> body,
                                                       @RequestHeader(value = "X-Idempotency-Key", required = false) String idemKey,
                                                       HttpServletRequest req) {
        boolean full = requireWrite(req);
        requireScope(req, id);
        Map<String, Object> data = idempotencyService.executeDb(idemKey, body == null ? Map.of("contractId", id) : body,
                req, () -> billingService.addReceipt(id, body, actor(req)));
        maskReceipt(data, full);
        return ApiResponse.ok(data);
    }

    @RequirePerm(PermissionMatrix.CONTRACT_BILLING_EDIT)
    @PostMapping("/receipts/{id}/void")
    public ApiResponse<Map<String, Object>> voidReceipt(@PathVariable String id,
                                                        @RequestHeader(value = "X-Idempotency-Key", required = false) String idemKey,
                                                        HttpServletRequest req) {
        boolean full = requireWrite(req);
        String contractId = billingService.contractIdOfReceipt(id);
        if (contractId != null) {
            requireScope(req, contractId);
        }
        Map<String, Object> data = idempotencyService.executeDb(idemKey, Map.of("receiptId", id), req,
                () -> billingService.voidReceipt(id, actor(req)));
        maskReceipt(data, full);
        return ApiResponse.ok(data);
    }

    @RequirePerm(PermissionMatrix.CONTRACT_BILLING_EDIT)
    @PostMapping("/contracts/{id}/remind")
    public ApiResponse<Map<String, Object>> remind(@PathVariable String id,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   @RequestHeader(value = "X-Idempotency-Key", required = false) String idemKey,
                                                   HttpServletRequest req) {
        requireWrite(req);
        requireScope(req, id);
        return ApiResponse.ok(idempotencyService.executeDb(idemKey, body == null ? Map.of("contractId", id) : body,
                req, () -> billingService.remind(id, body, actor(req))));
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_BILLING_EDIT, access = RequirePerm.Access.WRITE)
    @GetMapping("/contracts/{id}/remind-text")
    public ApiResponse<Map<String, Object>> remindText(@PathVariable String id,
                                                       @RequestParam(required = false) String planId,
                                                       HttpServletRequest req) {
        boolean full = requireWrite(req);
        requireScope(req, id);
        return ApiResponse.ok(billingService.remindText(id, planId, full));
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_BILLING_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/billing/summary")
    public ApiResponse<Map<String, Object>> summary(HttpServletRequest req) {
        boolean full = requireRead(req);
        Map<String, Object> data = billingService.summary(visibleContracts(req));
        AmountMask.mask(data, full, "receivable", "received", "owed", "overdue", "due", "unapplied");
        AmountMask.maskList(rows(data, "overduePlans"), full, "amount", "applied", "unpaid");
        AmountMask.maskList(rows(data, "paidPlans"), full, "amount", "applied", "unpaid");
        AmountMask.maskList(rows(data, "groups"), full, "receivable", "received", "owed");
        return ApiResponse.ok(data);
    }

    /** 金额是否可见；权限判定已上移到 @RequirePerm。 */
    private boolean requireRead(HttpServletRequest req) {
        return AmountMask.full(MultiRoleGate.roles(req));
    }

    private boolean requireWrite(HttpServletRequest req) {
        return AmountMask.full(MultiRoleGate.roles(req));
    }

    private String actor(HttpServletRequest req) {
        Object value = req.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        return value == null ? "" : String.valueOf(value);
    }

    private void maskPlans(Map<String, Object> data, boolean full) {
        AmountMask.maskList(rows(data, "plans"), full, "amount", "applied", "unpaid");
    }

    private void maskReceipt(Map<String, Object> data, boolean full) {
        AmountMask.mask(data, full, "amount");
        AmountMask.maskList(applies(data), full, "amount");
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> rows(Map<String, Object> data, String key) {
        return (List<Map<String, Object>>) data.get(key);
    }

    private List<Map<String, Object>> receipts(Map<String, Object> data) {
        return rows(data, "receipts");
    }

    private List<Map<String, Object>> applies(Map<String, Object> data) {
        return rows(data, "applies");
    }
}
