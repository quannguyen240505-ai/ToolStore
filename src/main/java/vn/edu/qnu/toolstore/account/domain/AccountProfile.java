package vn.edu.qnu.toolstore.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@Table(name = "account_profile")
public class AccountProfile {

    @EmbeddedId
    private UserAccountIdentifier accountId;

    @MapsId
    @OneToOne(optional = false)
    @JoinColumn(name = "account_id")
    private UserAccount account;

    @Column(nullable = false)
    private String fullName;

    @Column(nullable = false, unique = true)
    private String phone;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private boolean mustChangePassword;
    private long securityVersion;

    protected AccountProfile() {
    }

    AccountProfile(UserAccount account, String fullName, String phone, Instant createdAt) {
        this.account = Objects.requireNonNull(account);
        this.accountId = account.getId();
        this.fullName = Objects.requireNonNull(fullName);
        this.phone = Objects.requireNonNull(phone);
        this.createdAt = Objects.requireNonNull(createdAt);
        this.mustChangePassword = true;
    }

    public String fullName() {
        return fullName;
    }

    public boolean mustChangePassword() {
        return mustChangePassword;
    }

    public long securityVersion() {
        return securityVersion;
    }

    public void completePasswordChange() {
        mustChangePassword = false;
    }

    public long completeTemporaryPasswordChange() {
        securityVersion = Math.incrementExact(securityVersion);
        completePasswordChange();
        return securityVersion;
    }
}
