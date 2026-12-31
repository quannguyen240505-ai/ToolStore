package vn.edu.qnu.toolstore.account;

import org.salespointframework.useraccount.AuthenticationManagement;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AccountManagementService {

    private final AccountAccessService access;
    private final UserAccountManagement users;
    private final AuthenticationManagement authentication;

    AccountManagementService(AccountAccessService access, UserAccountManagement users,
            AuthenticationManagement authentication) {
        this.access = access;
        this.users = users;
        this.authentication = authentication;
    }

    @Transactional
    public void changeOwnPassword(PasswordCommand cmd) {
        var context = access.requireAuthenticatedAccount();
        var profile = access.lockForPasswordChange(context);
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

        var account = users.get(context.id()).orElseThrow(InvalidAccountSession::new);
        var existing = account.getPassword();
        if (!authentication.matches(UnencryptedPassword.of(cmd.current()), existing)) {
            throw new PasswordValidationException("current", "Không thể xác nhận mật khẩu hiện tại.");
        }

        var replacement = UnencryptedPassword.of(cmd.newPassword());
        if (profile.mustChangePassword() && authentication.matches(replacement, existing)) {
            throw new PasswordValidationException("newPassword", "Hãy nhập mật khẩu thay thế khác.");
        }
        users.changePassword(account, replacement);
        profile.completePasswordChange();
    }
}
