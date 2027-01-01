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

    // MySQL permits multiple NULL values but only one bootstrap OWNER slot.
    @Column(name = "owner_slot", unique = true, updatable = false)
    private Integer ownerSlot;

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

    public static AccountProfile forNewAccount(UserAccount account, String fullName, String phone, Instant createdAt) {
        return new AccountProfile(account, fullName, phone, createdAt);
    }

    public static AccountProfile forInitialOwner(UserAccount account, String fullName, String phone, Instant createdAt) {
        var profile = new AccountProfile(account, fullName, phone, createdAt);
        profile.ownerSlot = 1;
        profile.completePasswordChange();
        return profile;
    }

    public String fullName() {
        return fullName;
    }

    public String phone() {
        return phone;
    }

    public Instant createdAt() {
        return createdAt;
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
        var version = revokeSessions();
        completePasswordChange();
        return version;
    }

    public void updateContact(String fullName, String phone) {
        this.fullName = Objects.requireNonNull(fullName);
        this.phone = Objects.requireNonNull(phone);
    }

    public void requirePasswordChange() {
        mustChangePassword = true;
    }

    public long revokeSessions() {
        securityVersion = Math.incrementExact(securityVersion);
        return securityVersion;
    }
}
