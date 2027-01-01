/** Điều phối thanh toán và ghi nhận đơn; chỉ phụ thuộc các API đã công bố của CART/ACC/PRD/INV. */
@ApplicationModule(allowedDependencies = {
        "account", "product", "inventory", "cart::domain", "cart::repository",
        "cart::service", "cart::checkout-guard"
})
package vn.edu.qnu.toolstore.sale;

import org.springframework.modulith.ApplicationModule;
