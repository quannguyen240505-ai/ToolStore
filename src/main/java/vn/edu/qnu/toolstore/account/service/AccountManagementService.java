package vn.edu.qnu.toolstore.account.service;

import org.salespointframework.useraccount.AuthenticationManagement;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.dto.PasswordCommand;
import vn.edu.qnu.toolstore.account.security.InvalidAccountSession;

@Service
public class AccountManagementService {

    private final AccountSessionChecks checks;
    private final UserAccountManagement users;
    private final AuthenticationManagement authentication;

    AccountManagementService(AccountSessionChecks checks, UserAccountManagement users,
            AuthenticationManagement authentication) {
        this.checks = checks;
        this.users = users;
        this.authentication = authentication;
    }

    @Transactional
    public void changeOwnPassword(PasswordCommand cmd) {
        var current = checks.requireAuthenticatedAccount();
        var profile = checks.lockForPasswordChange(current);
        if (cmd.current() == null || cmd.current().isBlank()) {
            throw new PasswordValidationException("current", "Vui lòng nhập mật khẩu hiện tại.");
        }
        if (cmd.newPassword() == null || cmd.newPassword().isBlank()
                || cmd.newPassword().codePointCount(0, cmd.newPassword().length()) < 8) {
            throw new PasswordValidationException("newPassword", "Mật khẩu mới cần ít nhất 8 ký tự.");
        }
        if (!cmd.newPassword().equals(cmd.confirmation())) {
            throw new PasswordValidationException("confirmation", "Mật khẩu xác nhận chưa khớp.");
        }

        var account = users.get(current.session().accountId()).orElseThrow(InvalidAccountSession::new);
        var existing = account.getPassword();
        if (!authentication.matches(UnencryptedPassword.of(cmd.current()), existing)) {
            throw new PasswordValidationException("current", "Không thể xác nhận mật khẩu hiện tại.");
        }

        var replacement = UnencryptedPassword.of(cmd.newPassword());
        boolean temporary = profile.mustChangePassword();
        if (temporary && authentication.matches(replacement, existing)) {
            throw new PasswordValidationException("newPassword", "Hãy nhập mật khẩu thay thế khác.");
        }
        users.changePassword(account, replacement);
        if (temporary) {
            var version = profile.completeTemporaryPasswordChange();
            current.session().refreshVersionAfterCommit(version);
        }
    }
}
