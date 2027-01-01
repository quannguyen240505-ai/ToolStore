package vn.edu.qnu.toolstoremapping;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "m03_checkout_attempt")
public class MappingCheckoutAttempt {

    public enum State {
        OPEN, PROCESSING, ENDED, COMPLETED, FAILED
    }

    @Id
    private UUID attemptId = UUID.randomUUID();

    @Column(nullable = false)
    private UUID cartId;
    private Instant confirmedAt;
    private long totalVnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private State state = State.OPEN;

    protected MappingCheckoutAttempt() {
    }

    public MappingCheckoutAttempt(UUID cartId, Instant confirmedAt, long totalVnd) {
        this.cartId = cartId;
        this.confirmedAt = confirmedAt;
        this.totalVnd = totalVnd;
    }

    public UUID getAttemptId() {
        return attemptId;
    }

    public State getState() {
        return state;
    }

    public void accept() {
        state = State.PROCESSING;
    }

    public void complete() {
        state = State.COMPLETED;
    }
}
