package vn.edu.qnu.toolstore.account.security;

import jakarta.servlet.http.HttpSession;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
public class AccountSessionRegistry {

    private final Set<HttpSession> sessions = ConcurrentHashMap.newKeySet();

    void add(HttpSession session) {
        sessions.add(session);
    }

    void remove(HttpSession session) {
        sessions.remove(session);
    }

    public void revokeAfterCommit(UserAccountIdentifier accountId, long version) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                sessions.forEach(session -> AccountSession.invalidateOlderVersion(session, accountId, version));
            }
        });
    }
}
