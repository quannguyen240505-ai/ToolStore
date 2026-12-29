package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.salespointframework.useraccount.UserAccount;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;

@Entity
@Table(name = "m03_account_profile")
public class MappingAccountProfile {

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

    protected MappingAccountProfile() {
    }

    public MappingAccountProfile(UserAccount account, String fullName, String phone, Instant createdAt) {
        this.accountId = account.getId();
        this.account = account;
        this.fullName = fullName;
        this.phone = phone;
        this.createdAt = createdAt;
        this.mustChangePassword = true;
    }

    public UserAccount getAccount() {
        return account;
    }

    public String getFullName() {
        return fullName;
    }

    public boolean isMustChangePassword() {
        return mustChangePassword;
    }

    public long getSecurityVersion() {
        return securityVersion;
    }

    public void revokeSessions() {
        securityVersion = Math.incrementExact(securityVersion);
    }
}
