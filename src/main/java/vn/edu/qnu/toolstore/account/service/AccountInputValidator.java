package vn.edu.qnu.toolstore.account.service;

import jakarta.validation.Validator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.salespointframework.useraccount.Role;
import org.springframework.stereotype.Component;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.dto.CreateAccountCommand;
import vn.edu.qnu.toolstore.account.dto.UpdateAccountCommand;

@Component
class AccountInputValidator {

    private final Validator validator;

    AccountInputValidator(Validator validator) {
        this.validator = validator;
    }

    CreateAccountCommand validateCreate(CreateAccountCommand command) {
        var errors = new LinkedHashMap<String, String>();
        var username = normalizeUsername(command.username(), errors);
        var contact = normalizeContact(command.fullName(), command.email(), command.phone(), errors);
        if (!isManagedRole(command.role())) {
            errors.put("role", "Chọn vai trò Quản lý hoặc Nhân viên bán hàng.");
        }
        rejectErrors(errors);
        return new CreateAccountCommand(username, contact.fullName(), contact.email(), contact.phone(), command.role());
    }

    UpdateAccountCommand validateContact(UpdateAccountCommand command) {
        var errors = new LinkedHashMap<String, String>();
        var contact = normalizeContact(command.fullName(), command.email(), command.phone(), errors);
        rejectErrors(errors);
        return contact;
    }

    CreateAccountCommand validateOwner(String username, String fullName, String email, String phone) {
        var errors = new LinkedHashMap<String, String>();
        var canonical = normalizeUsername(username, errors);
        var contact = normalizeContact(fullName, email, phone, errors);
        rejectErrors(errors);
        return new CreateAccountCommand(canonical, contact.fullName(), contact.email(), contact.phone(), AccountRoles.OWNER);
    }

    static boolean isManagedRole(Role role) {
        return AccountRoles.MANAGER.equals(role) || AccountRoles.STAFF.equals(role);
    }

    static void rejectErrors(Map<String, String> errors) {
        if (!errors.isEmpty()) {
            throw new AccountValidationException(errors);
        }
    }

    private static String normalizeUsername(String raw, Map<String, String> errors) {
        var username = clean(raw).toLowerCase(Locale.ROOT);
        requireText(username, "username", "Vui lòng nhập tên đăng nhập.", errors);
        return username;
    }

    private UpdateAccountCommand normalizeContact(String fullName, String email, String phone,
            Map<String, String> errors) {
        var name = clean(fullName);
        var address = clean(email).toLowerCase(Locale.ROOT);
        var number = clean(phone);
        if (number.startsWith("+84")) {
            number = "0" + number.substring(3);
        }
        requireText(name, "fullName", "Vui lòng nhập họ tên.", errors);
        requireText(address, "email", "Vui lòng nhập email.", errors);
        if (!errors.containsKey("email")
                && !validator.validateValue(UpdateAccountCommand.class, "email", address).isEmpty()) {
            errors.put("email", "Email không đúng định dạng.");
        }
        if (!number.matches("0[0-9]{9}")) {
            errors.put("phone", "Nhập số điện thoại Việt Nam 10 chữ số hoặc dạng +84 tương ứng.");
        }
        return new UpdateAccountCommand(name, address, number);
    }

    private static String clean(String text) {
        return text == null ? "" : text.strip();
    }

    private static void requireText(String text, String field, String requiredMessage, Map<String, String> errors) {
        if (text.isEmpty()) {
            errors.put(field, requiredMessage);
        } else if (text.codePointCount(0, text.length()) > 255) {
            errors.put(field, "Trường này được nhập tối đa 255 ký tự.");
        }
    }
}
