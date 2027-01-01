package vn.edu.qnu.toolstore.cart.domain;

import org.springframework.modulith.NamedInterface;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "cart_mutation_receipt")
@IdClass(CartMutationReceipt.Key.class)
@NamedInterface(name = "domain", propagate = false)
public class CartMutationReceipt {

    @Id
    @Column(name = "cart_id", nullable = false, updatable = false)
    private UUID cartId;

    @Id
    @Column(name = "request_id", nullable = false, updatable = false)
    private UUID requestId;

    @Column(name = "command_hash", nullable = false, updatable = false, length = 64)
    private String commandHash;

    @Column(name = "committed_version", nullable = false, updatable = false)
    private long committedVersion;

    protected CartMutationReceipt() {
        // JPA
    }

    public CartMutationReceipt(UUID cartId, UUID requestId, String commandHash, long committedVersion) {
        this.cartId = Objects.requireNonNull(cartId);
        this.requestId = Objects.requireNonNull(requestId);
        if (commandHash == null || !commandHash.matches("[0-9a-f]{64}") || committedVersion <= 0) {
            throw new IllegalArgumentException("Biên nhận thao tác giỏ không hợp lệ");
        }
        this.commandHash = commandHash;
        this.committedVersion = committedVersion;
    }

    public UUID getCartId() {
        return cartId;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public String getCommandHash() {
        return commandHash;
    }

    public long getCommittedVersion() {
        return committedVersion;
    }

    // Khóa kép giới hạn requestId trong phạm vi từng giỏ.
    public record Key(UUID cartId, UUID requestId) implements Serializable {
    }
}

