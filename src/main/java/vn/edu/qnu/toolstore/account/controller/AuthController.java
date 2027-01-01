package vn.edu.qnu.toolstore.account.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.account.dto.PasswordCommand;
import vn.edu.qnu.toolstore.account.security.AccountSession;
import vn.edu.qnu.toolstore.account.security.InvalidAccountSession;
import vn.edu.qnu.toolstore.account.security.SecurityConfig;
import vn.edu.qnu.toolstore.account.service.AccountManagementService;
import vn.edu.qnu.toolstore.account.service.PasswordValidationException;

@Controller
class AuthController {

    private final AccountAccessService access;
    private final AccountManagementService accounts;

    AuthController(AccountAccessService access, AccountManagementService accounts) {
        this.access = access;
        this.accounts = accounts;
    }

    @GetMapping(SecurityConfig.LOGIN)
    String loginPage(HttpServletRequest request, Model model) {
        if (request.getParameter("usernameRequired") != null) {
            model.addAttribute("usernameError", "Vui lòng nhập username.");
        }
        if (request.getParameter("passwordRequired") != null) {
            model.addAttribute("passwordError", "Vui lòng nhập mật khẩu.");
        }
        return "account/login";
    }

    @GetMapping("/")
    String home(Model model) {
        if (!AccountSession.hasAccountPrincipal()) {
            return "foundation";
        }
        var account = access.requireCurrentAccount();
        model.addAttribute("userName", account.fullName());
        model.addAttribute("role", account.role().getName());
        model.addAttribute("links", account.role().equals(AccountRoles.OWNER)
                ? Map.of("products", "/products", "inventory", "/inventory", "account", AccountAdminController.PATH)
                : Map.of("products", "/products", "inventory", "/inventory"));
        return "account/home";
    }

    @GetMapping(SecurityConfig.PASSWORD)
    String changePasswordPage(Model model) {
        var account = access.requireAuthenticatedAccount();
        model.addAttribute("passwordRequired", account.mustChangePassword());
        model.addAttribute("userName", account.fullName());
        model.addAttribute("role", account.mustChangePassword() ? "" : account.role().getName());
        model.addAttribute("links", account.mustChangePassword() ? Map.of()
                : (account.role().equals(AccountRoles.OWNER)
                        ? Map.of("products", "/products", "inventory", "/inventory", "account", AccountAdminController.PATH)
                        : Map.of("products", "/products", "inventory", "/inventory")));
        return "account/password";
    }

    @PostMapping(SecurityConfig.PASSWORD)
    String changePassword(@RequestParam(required = false) String current,
            @RequestParam(required = false) String newPassword,
            @RequestParam(required = false) String confirmation, Model model, HttpServletResponse response) {
        changePasswordPage(model);
        try {
            accounts.changeOwnPassword(new PasswordCommand(current, newPassword, confirmation));
        } catch (PasswordValidationException ex) {
            model.addAttribute(ex.field() + "Error", ex.getMessage());
            return "account/password";
        } catch (DataAccessException | TransactionException ex) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            model.addAttribute("passwordUnavailable", true);
            return "account/password";
        }
        return "redirect:/?passwordChanged";
    }

    @ExceptionHandler(InvalidAccountSession.class)
    String expiredSession() {
        return "redirect:" + SecurityConfig.LOGIN_EXPIRED;
    }
}
