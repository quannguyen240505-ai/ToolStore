package vn.edu.qnu.toolstore.account.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.dto.AccountView;
import vn.edu.qnu.toolstore.account.dto.CreateAccountCommand;
import vn.edu.qnu.toolstore.account.dto.TemporaryCredential;
import vn.edu.qnu.toolstore.account.dto.UpdateAccountCommand;
import vn.edu.qnu.toolstore.account.service.AccountManagementService;
import vn.edu.qnu.toolstore.account.service.AccountStateException;
import vn.edu.qnu.toolstore.account.service.AccountValidationException;

@Controller
@RequestMapping(AccountAdminController.PATH)
class AccountAdminController {

    static final String PATH = "/account";
    private static final String TEMPLATE = "account/admin";
    private static final Map<String, String> SUCCESS = Map.of(
            "edit", "Đã ghi nhận thay đổi thông tin tài khoản.",
            "role", "Đã đổi vai trò và vô hiệu các phiên cũ.",
            "lock", "Đã khóa tài khoản và vô hiệu các phiên cũ.",
            "unlock", "Đã mở khóa tài khoản.");

    private final AccountAccessService access;
    private final AccountManagementService accounts;

    AccountAdminController(AccountAccessService access, AccountManagementService accounts) {
        this.access = access;
        this.accounts = accounts;
    }

    @GetMapping
    String accounts(@RequestParam(required = false) String dialog, @RequestParam(required = false) String done,
            Model model) {
        prepare(model);
        if ("create".equals(dialog)) {
            model.addAttribute("dialog", "create");
        }
        if (done != null) {
            model.addAttribute("message", SUCCESS.get(done));
        }
        return TEMPLATE;
    }

    @GetMapping("/{id}/{action:manage|edit|role|lock|unlock|reset}")
    String accountDialog(@PathVariable String id, @PathVariable String action, Model model) {
        var rows = prepare(model);
        model.addAttribute("target", findTarget(rows, id));
        model.addAttribute("dialog", action);
        return TEMPLATE;
    }

    @PostMapping
    String create(@RequestParam Map<String, String> fields, Model model, HttpServletResponse response) {
        requireFields(fields, "username", "fullName", "email", "phone", "role");
        try {
            var credential = accounts.create(new CreateAccountCommand(fields.get("username"), fields.get("fullName"),
                    fields.get("email"), fields.get("phone"), role(fields.get("role"))));
            return showCredential(credential, "Tạo tài khoản thành công", true, model, response);
        } catch (AccountValidationException ex) {
            return invalidForm(ex, "create", null, fields, model, response);
        }
    }

    @PostMapping("/{id}/{action:edit|role|lock|unlock|reset}")
    String update(@PathVariable String id, @PathVariable String action, @RequestParam Map<String, String> fields,
            Model model, HttpServletResponse response) {
        var accountId = UserAccountIdentifier.of(id);
        try {
            switch (action) {
                case "edit" -> {
                    requireFields(fields, "fullName", "email", "phone");
                    accounts.update(accountId, new UpdateAccountCommand(fields.get("fullName"), fields.get("email"),
                            fields.get("phone")));
                }
                case "role" -> {
                    requireFields(fields, "role");
                    accounts.changeRole(accountId, role(fields.get("role")));
                }
                case "lock" -> {
                    requireFields(fields);
                    accounts.lock(accountId);
                }
                case "unlock" -> {
                    requireFields(fields);
                    accounts.unlock(accountId);
                }
                case "reset" -> {
                    requireFields(fields);
                    return showCredential(accounts.resetPassword(accountId), "Đặt lại mật khẩu thành công",
                            false, model, response);
                }
                default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } catch (AccountValidationException ex) {
            return invalidForm(ex, action, id, fields, model, response);
        }
        return "redirect:" + PATH + "?done=" + action;
    }

    @ExceptionHandler(AccountStateException.class)
    String accountState(AccountStateException exception, Model model, HttpServletResponse response) {
        response.setStatus(exception.targetMissing() ? 404 : 409);
        prepare(model);
        model.addAttribute("problem", exception.getMessage());
        return TEMPLATE;
    }

    @ExceptionHandler(ResponseStatusException.class)
    String invalidRequest(ResponseStatusException exception, Model model, HttpServletResponse response) {
        response.setStatus(exception.getStatusCode().value());
        prepare(model);
        model.addAttribute("problem", "Không thể thực hiện yêu cầu. Vui lòng chọn lại thao tác.");
        return TEMPLATE;
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    String unavailable(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        return "account/admin-unavailable";
    }

    private List<AccountView> prepare(Model model) {
        var owner = access.requireRole(AccountRoles.OWNER);
        var rows = accounts.listManagedAccounts();
        model.addAttribute("rows", rows);
        model.addAttribute("userName", owner.fullName());
        model.addAttribute("links", Map.of("products", "/products", "inventory", "/inventory", "account", PATH));
        return rows;
    }

    private String showCredential(TemporaryCredential credential, String title, boolean created, Model model,
            HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        model.addAttribute("credential", credential);
        model.addAttribute("credentialTitle", title);
        try {
            var rows = prepare(model);
            model.addAttribute("target", findTarget(rows, credential.accountId().toString()));
            model.addAttribute("dialog", "credential");
            return TEMPLATE;
        } catch (DataAccessException | TransactionException | ResponseStatusException exception) {
            model.addAttribute("created", created);
            return "account/admin-credential-fallback";
        }
    }

    private String invalidForm(AccountValidationException exception, String dialog, String id,
            Map<String, String> fields, Model model, HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        var rows = prepare(model);
        if (id != null) {
            model.addAttribute("target", findTarget(rows, id));
        }
        model.addAttribute("dialog", dialog);
        model.addAttribute("fields", fields);
        model.addAttribute("errors", exception.errors());
        return TEMPLATE;
    }

    private static AccountView findTarget(List<AccountView> rows, String id) {
        return rows.stream().filter(row -> row.id().toString().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static Role role(String name) {
        return name == null || name.isBlank() ? null : Role.of(name);
    }

    private static void requireFields(Map<String, String> fields, String... allowed) {
        var allowedFields = List.of(allowed);
        if (fields.keySet().stream().anyMatch(field -> !"_csrf".equals(field) && !allowedFields.contains(field))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }
}
