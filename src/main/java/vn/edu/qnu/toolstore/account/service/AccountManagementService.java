package vn.edu.qnu.toolstore.account.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.salespointframework.useraccount.AuthenticationManagement;
import org.salespointframework.useraccount.Password.UnencryptedPassword;
import org.salespointframework.useraccount.Role;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.salespointframework.useraccount.UserAccountManagement;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.dto.AccountView;
import vn.edu.qnu.toolstore.account.dto.CreateAccountCommand;
import vn.edu.qnu.toolstore.account.dto.CreateOwnerCommand;
import vn.edu.qnu.toolstore.account.dto.PasswordCommand;
import vn.edu.qnu.toolstore.account.dto.TemporaryCredential;
import vn.edu.qnu.toolstore.account.dto.UpdateAccountCommand;
import vn.edu.qnu.toolstore.account.repository.AccountProfileRepository;
import vn.edu.qnu.toolstore.account.security.AccountSessionRegistry;
import vn.edu.qnu.toolstore.account.security.InvalidAccountSession;

@Service
public class AccountManagementService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Comparator<UserAccountIdentifier> ACCOUNT_LOCK_ORDER =
            Comparator.comparing(UserAccountIdentifier::toString);

    private final AccountSessionChecks checks;
    private final UserAccountManagement users;
    private final AuthenticationManagement authentication;
    private final AccountAccessService access;
    private final AccountProfileRepository profiles;
    private final AccountInputValidator validator;
    private final AccountSessionRegistry sessions;
    private final Clock clock;

    AccountManagementService(AccountSessionChecks checks, UserAccountManagement users,
            AuthenticationManagement authentication, AccountAccessService access, AccountProfileRepository profiles,
            AccountInputValidator validator, AccountSessionRegistry sessions, Clock clock) {
        this.checks = checks;
        this.users = users;
        this.authentication = authentication;
        this.access = access;
        this.profiles = profiles;
        this.validator = validator;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<AccountView> listManagedAccounts() {
        access.requireRole(AccountRoles.OWNER);
        return users.findAll().stream()
                .filter(account -> AccountRoles.businessRole(account).filter(AccountInputValidator::isManagedRole).isPresent())
                .sorted(Comparator.comparing(UserAccount::getUsername))
                .map(this::toView)
                .toList();
    }

    @Transactional
    public TemporaryCredential create(CreateAccountCommand cmd) {
        var actor = access.requireRole(AccountRoles.OWNER);
        access.recheckForWrite(actor);
        var input = validator.validateCreate(cmd);
        validateUnique(input.username(), input.email(), input.phone(), null);
        var password = temporaryPassword();
        var account = users.create(input.username(), UnencryptedPassword.of(password), input.email(), input.role());
        profiles.save(AccountProfile.forNewAccount(account, input.fullName(), input.phone(), Instant.now(clock)));
        return new TemporaryCredential(account.getId(), password);
    }

    @Transactional
    public void update(UserAccountIdentifier id, UpdateAccountCommand cmd) {
        var target = lockManagedAccount(id);
        var contact = validator.validateContact(cmd);
        validateUnique(null, contact.email(), contact.phone(), id);
        target.profile().updateContact(contact.fullName(), contact.phone());
        target.account().setEmail(contact.email());
        users.save(target.account());
    }

    @Transactional
    public void lock(UserAccountIdentifier id) {
        var target = lockManagedAccount(id);
        if (!target.account().isEnabled()) {
            throw new AccountStateException("Tài khoản đã bị khóa. Vui lòng tải lại danh sách.", false);
        }
        target.account().setEnabled(false);
        revokeSessions(target);
        users.save(target.account());
    }

    @Transactional
    public void unlock(UserAccountIdentifier id) {
        var target = lockManagedAccount(id);
        if (target.account().isEnabled()) {
            throw new AccountStateException("Tài khoản đang hoạt động. Vui lòng tải lại danh sách.", false);
        }
        target.account().setEnabled(true);
        users.save(target.account());
    }

    @Transactional
    public void changeRole(UserAccountIdentifier id, Role role) {
        var target = lockManagedAccount(id);
        if (!AccountInputValidator.isManagedRole(role)) {
            throw new AccountValidationException(Map.of("role", "Chọn vai trò Quản lý hoặc Nhân viên bán hàng."));
        }
        if (target.role().equals(role)) {
            throw new AccountStateException("Vai trò được chọn đang là vai trò hiện tại.", false);
        }
        target.account().remove(target.role());
        target.account().add(role);
        revokeSessions(target);
        users.save(target.account());
    }

    @Transactional
    public TemporaryCredential resetPassword(UserAccountIdentifier id) {
        var target = lockManagedAccount(id);
        String password;
        UnencryptedPassword replacement;
        do {
            password = temporaryPassword();
            replacement = UnencryptedPassword.of(password);
        } while (authentication.matches(replacement, target.account().getPassword()));
        target.profile().requirePasswordChange();
        revokeSessions(target);
        users.changePassword(target.account(), replacement);
        return new TemporaryCredential(id, password);
    }

    @Transactional
    void initializeOwner(CreateOwnerCommand cmd) {
        if (users.findAll().stream().anyMatch(account -> account.hasRole(AccountRoles.OWNER))) {
            return;
        }
        var input = validator.validateOwner(cmd.username(), cmd.fullName(), cmd.email(), cmd.phone());
        var password = cmd.password();
        if (password == null || password.isBlank() || password.codePointCount(0, password.length()) < 8) {
            throw new AccountValidationException(Map.of("password", "Mật khẩu OWNER cần ít nhất 8 ký tự."));
        }
        validateUnique(input.username(), input.email(), input.phone(), null);
        var account = users.create(input.username(), UnencryptedPassword.of(password), input.email(), AccountRoles.OWNER);
        profiles.save(AccountProfile.forInitialOwner(account, input.fullName(), input.phone(), Instant.now(clock)));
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

    private ManagedAccount lockManagedAccount(UserAccountIdentifier id) {
        var actor = access.requireRole(AccountRoles.OWNER);
        if (id == null || id.equals(actor.id())) {
            throw missingTarget();
        }
        AccountProfile target = null;
        for (var candidate : List.of(actor.id(), id).stream().sorted(ACCOUNT_LOCK_ORDER).toList()) {
            var locked = profiles.lockById(candidate);
            if (candidate.equals(id)) {
                target = locked.orElse(null);
            }
        }
        access.recheckForWrite(actor);
        var account = users.get(id).orElseThrow(AccountManagementService::missingTarget);
        var role = AccountRoles.businessRole(account).filter(AccountInputValidator::isManagedRole)
                .orElseThrow(AccountManagementService::missingTarget);
        if (target == null) {
            throw missingTarget();
        }
        return new ManagedAccount(account, target, role);
    }

    private void validateUnique(String username, String email, String phone, UserAccountIdentifier excludedId) {
        var errors = new LinkedHashMap<String, String>();
        if (username != null && users.findByUsername(username).isPresent()) {
            errors.put("username", "Tên đăng nhập đã tồn tại.");
        }
        if (excludedId == null ? profiles.existsAccountEmail(email)
                : profiles.existsAccountEmailAndIdNot(email, excludedId)) {
            errors.put("email", "Email đã được sử dụng.");
        }
        if (excludedId == null ? profiles.existsByPhone(phone) : profiles.existsByPhoneAndIdNot(phone, excludedId)) {
            errors.put("phone", "Số điện thoại đã được sử dụng.");
        }
        AccountInputValidator.rejectErrors(errors);
    }

    private AccountView toView(UserAccount account) {
        var profile = profiles.findById(account.getId())
                .orElseThrow(() -> new DataRetrievalFailureException("Không thể tải hồ sơ tài khoản."));
        return new AccountView(account.getId(), account.getUsername(), profile.fullName(), account.getEmail(),
                profile.phone(), AccountRoles.businessRole(account).orElseThrow(), account.isEnabled(),
                profile.createdAt(), profile.mustChangePassword());
    }

    private void revokeSessions(ManagedAccount target) {
        var version = target.profile().revokeSessions();
        sessions.revokeAfterCommit(target.account().getId(), version);
    }

    private static String temporaryPassword() {
        var random = new byte[18];
        RANDOM.nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private static AccountStateException missingTarget() {
        return new AccountStateException("Không tìm thấy tài khoản trong phạm vi quản trị.", true);
    }

    private record ManagedAccount(UserAccount account, AccountProfile profile, Role role) {
    }
}
