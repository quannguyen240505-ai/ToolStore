package vn.edu.qnu.toolstore.cart;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
import vn.edu.qnu.toolstore.ToolStoreApplication;
import vn.edu.qnu.toolstore.cart.domain.CartLine;
import vn.edu.qnu.toolstore.cart.domain.StaffCart;
import vn.edu.qnu.toolstore.cart.repository.StaffCartRepository;
import vn.edu.qnu.toolstore.cart.service.CartLineView;
import vn.edu.qnu.toolstore.cart.service.CartService;
import vn.edu.qnu.toolstore.cart.service.CartView;

/** Kiểm tra các type SALE thật sự dùng được công bố, không mở toàn bộ CART. */
class CartSaleBoundaryTest {

    @Test
    void checkoutUsesOnlyNamedCartContracts() {
        var modules = ApplicationModules.of(ToolStoreApplication.class);
        var cart = modules.getModuleByName("vn.edu.qnu.toolstore.cart").orElseThrow();
        var sale = modules.getModuleByName("vn.edu.qnu.toolstore.sale").orElseThrow();

        assertFalse(cart.isOpen());
        assertFalse(sale.isOpen());
        var contracts = cart.getNamedInterfaces();
        var domain = contracts.getByName("domain").orElseThrow();
        var repository = contracts.getByName("repository").orElseThrow();
        var service = contracts.getByName("service").orElseThrow();
        var checkout = contracts.getByName("checkout-guard").orElseThrow();

        assertTrue(domain.contains(StaffCart.class));
        assertTrue(domain.contains(CartLine.class));
        assertTrue(repository.contains(StaffCartRepository.class));
        assertTrue(service.contains(CartService.class));
        assertTrue(service.contains(CartView.class));
        assertTrue(service.contains(CartLineView.class));
        assertTrue(checkout.contains(CartCheckoutGuard.class));
        assertTrue(checkout.contains(CartCheckoutGuard.Active.class));

        // Các lớp thực thi và xử lý nội bộ không được xuất cho SALE.
        for (var type : new String[] {"JpaStaffCartRepository", "CartMutation", "CartInspection"}) {
            assertFalse(cart.isExposed(cart.getType(type).orElseThrow()));
        }
        sale.verifyDependencies(modules);
    }
}
