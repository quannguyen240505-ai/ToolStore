package vn.edu.qnu.toolstore.account;

import java.util.Optional;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.data.repository.Repository;

interface AccountProfileRepository extends Repository<AccountProfile, UserAccountIdentifier>, AccountProfileLock {

    Optional<AccountProfile> findById(UserAccountIdentifier id);

    AccountProfile save(AccountProfile profile);
}
