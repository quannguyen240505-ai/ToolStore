package vn.edu.qnu.toolstore.account;

import java.util.Optional;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

interface AccountProfileLock {

    Optional<AccountProfile> lockById(UserAccountIdentifier id);
}
