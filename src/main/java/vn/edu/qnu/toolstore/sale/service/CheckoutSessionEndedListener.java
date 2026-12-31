package vn.edu.qnu.toolstore.sale.service;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import vn.edu.qnu.toolstore.account.SessionEndedEvent;

@Component
class CheckoutSessionEndedListener {

    private final CheckoutService checkout;

    CheckoutSessionEndedListener(CheckoutService checkout) {
        this.checkout = checkout;
    }

    // ACC phát sau khi phiên đã vô hiệu và ngoài transaction ACC.
    // Gọi qua Spring proxy để transaction của CheckoutService thực sự được mở.
    @EventListener
    void onSessionEnded(SessionEndedEvent event) {
        checkout.endOpenForSession(event.sessionId());
    }
}
