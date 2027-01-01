package vn.edu.qnu.toolstore.account.repository;

import java.util.Optional;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;

interface AccountProfileLock {

    Optional<AccountProfile> lockById(UserAccountIdentifier id);
}
