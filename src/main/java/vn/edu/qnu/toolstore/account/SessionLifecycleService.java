package vn.edu.qnu.toolstore.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SessionLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(SessionLifecycleService.class);
    private final ApplicationEventPublisher events;
    private final TransactionTemplate withoutTransaction;

    SessionLifecycleService(ApplicationEventPublisher events, PlatformTransactionManager transactionManager) {
        this.events = events;
        this.withoutTransaction = new TransactionTemplate(transactionManager);
        this.withoutTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
    }

    public void onSessionEnded(String sessionId) {
        var event = new SessionEndedEvent(sessionId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    publish(event);
                }
            });
        } else {
            publish(event);
        }
    }

    private void publish(SessionEndedEvent event) {
        try {
            withoutTransaction.executeWithoutResult(status -> events.publishEvent(event));
        } catch (RuntimeException ex) {
            // The session is already invalid. Downstream cleanup owns retries.
            log.error("A session-ended listener failed ({})", ex.getClass().getSimpleName());
        }
    }
}
