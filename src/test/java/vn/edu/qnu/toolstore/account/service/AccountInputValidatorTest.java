package vn.edu.qnu.toolstore.account.service;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import vn.edu.qnu.toolstore.account.domain.AccountRoles;
import vn.edu.qnu.toolstore.account.dto.CreateAccountCommand;
import vn.edu.qnu.toolstore.account.dto.UpdateAccountCommand;

import static org.junit.jupiter.api.Assertions.*;

class AccountInputValidatorTest {

    @Test
    void normalizesTheApprovedContactFormatsAndUsername() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = new AccountInputValidator(factory.getValidator());
            var input = validator.validateCreate(new CreateAccountCommand("  MANAGER01 ", " QA Quản lý ",
                    " QA@EXAMPLE.TEST ", "+84900000001", AccountRoles.MANAGER));
            assertEquals("manager01", input.username());
            assertEquals("QA Quản lý", input.fullName());
            assertEquals("qa@example.test", input.email());
            assertEquals("0900000001", input.phone());
        }
    }

    @Test
    void reportsMissingFieldsAndRejectsTheOwnerRoleForAccountCreation() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = new AccountInputValidator(factory.getValidator());
            var error = assertThrows(AccountValidationException.class, () -> validator.validateCreate(
                    new CreateAccountCommand(" ", null, " ", "", AccountRoles.OWNER)));
            assertEquals(5, error.errors().size());
            assertTrue(error.errors().keySet().containsAll(java.util.Set.of("username", "fullName", "email", "phone", "role")));
        }
    }

    @Test
    void rejectsMalformedEmailAndNonCanonicalizablePhone() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = new AccountInputValidator(factory.getValidator());
            var error = assertThrows(AccountValidationException.class, () -> validator.validateContact(
                    new UpdateAccountCommand("QA", "qa-at-example.test", "+84123")));
            assertEquals(java.util.Set.of("email", "phone"), error.errors().keySet());
        }
    }
}
