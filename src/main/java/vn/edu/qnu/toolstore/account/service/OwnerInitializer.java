package vn.edu.qnu.toolstore.account.service;

import org.salespointframework.core.DataInitializer;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import vn.edu.qnu.toolstore.account.dto.CreateOwnerCommand;

@Component
class OwnerInitializer implements DataInitializer {

    private final Environment environment;
    private final AccountManagementService accounts;

    OwnerInitializer(Environment environment, AccountManagementService accounts) {
        this.environment = environment;
        this.accounts = accounts;
    }

    @Override
    public void initialize() {
        var username = environment.getProperty("TOOLSTORE_OWNER_USERNAME");
        var fullName = environment.getProperty("TOOLSTORE_OWNER_FULL_NAME");
        var email = environment.getProperty("TOOLSTORE_OWNER_EMAIL");
        var phone = environment.getProperty("TOOLSTORE_OWNER_PHONE");
        var password = environment.getProperty("TOOLSTORE_OWNER_PASSWORD");
        if (username == null && fullName == null && email == null && phone == null && password == null) {
            return;
        }
        accounts.initializeOwner(new CreateOwnerCommand(username, fullName, email, phone, password));
    }
}
