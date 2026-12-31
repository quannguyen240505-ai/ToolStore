package vn.edu.qnu.toolstore.cart.repository;

import java.util.Optional;
import java.util.UUID;
import org.salespointframework.useraccount.UserAccount.UserAccountIdentifier;
import vn.edu.qnu.toolstore.cart.domain.CartMutationReceipt;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;

public interface StaffCartRepository {

    Optional<StaffCart> findByOwnerId(UserAccountIdentifier ownerId);

    Optional<StaffCart> findById(UUID cartId);

    // Gọi sau khi ACC đã khóa tài khoản; Optional.empty() nghĩa là chưa có giỏ.
    Optional<StaffCart> lockByOwner(UserAccountIdentifier ownerId);

    StaffCart save(StaffCart cart);

    Optional<CartMutationReceipt> findReceipt(UUID cartId, UUID requestId);

    void saveReceipt(CartMutationReceipt receipt);
}
