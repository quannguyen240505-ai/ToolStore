package vn.edu.qnu.toolstore.account.repository;

import java.util.Optional;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.data.repository.Repository;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;

public interface AccountProfileRepository extends Repository<AccountProfile, UserAccountIdentifier>, AccountProfileLock {

    Optional<AccountProfile> findById(UserAccountIdentifier id);

    AccountProfile save(AccountProfile profile);
}
