package vn.edu.qnu.toolstore.account.domain;

import java.time.Instant;
import org.salespointframework.useraccount.UserAccount;

/** Creates ACC profiles for integration tests without exposing their production constructor. */
public final class AccountProfileFixtures {

    private AccountProfileFixtures() {
    }

    public static AccountProfile profile(UserAccount account, String phone, boolean temporary) {
        var profile = new AccountProfile(account, "Nhân viên kiểm thử", phone, Instant.now());
        if (!temporary) {
            profile.completePasswordChange();
        }
        return profile;
    }
}
