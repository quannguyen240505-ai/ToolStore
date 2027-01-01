package vn.edu.qnu.toolstore.account.repository;

import java.util.Optional;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import vn.edu.qnu.toolstore.account.domain.AccountProfile;

public interface AccountProfileRepository extends Repository<AccountProfile, UserAccountIdentifier>, AccountProfileLock {

    Optional<AccountProfile> findById(UserAccountIdentifier id);

    boolean existsByPhone(String phone);

    @Query("select count(u) > 0 from UserAccount u where u.email = :email")
    boolean existsAccountEmail(@Param("email") String email);

    @Query("select count(u) > 0 from UserAccount u where u.email = :email and u.id <> :id")
    boolean existsAccountEmailAndIdNot(@Param("email") String email, @Param("id") UserAccountIdentifier id);

    @Query("select count(p) > 0 from AccountProfile p where p.phone = :phone and p.accountId <> :id")
    boolean existsByPhoneAndIdNot(@Param("phone") String phone, @Param("id") UserAccountIdentifier id);

    AccountProfile save(AccountProfile profile);
}
