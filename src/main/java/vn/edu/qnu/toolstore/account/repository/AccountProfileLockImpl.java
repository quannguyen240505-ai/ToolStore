package vn.edu.qnu.toolstore.account.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;

class AccountProfileLockImpl implements AccountProfileLock {

    private final EntityManager entityManager;

    AccountProfileLockImpl(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AccountProfile> lockById(UserAccountIdentifier id) {
        var profile = entityManager.find(AccountProfile.class, id, LockModeType.PESSIMISTIC_WRITE);
        if (profile != null) {
            // A caller can already have read the profile or UserAccount in this transaction.
            entityManager.refresh(profile, LockModeType.PESSIMISTIC_WRITE);
            entityManager.refresh(entityManager.find(UserAccount.class, id));
        }
        return Optional.ofNullable(profile);
    }
}
