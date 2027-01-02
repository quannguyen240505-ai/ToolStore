package vn.edu.qnu.toolstore.sale.controller;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Proxy;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class SaleControllerTest {
    @Test
    void pageUsesActualHttpSessionAndServerIssuedId() {
        var id = UUID.randomUUID();
        var page = SaleController.page(request(id), id);
        assertEquals("fixture-session", page.sessionId());
        assertEquals(id, page.pageId());
    }

    @Test
    void staleOrForgedPageDoesNotCreateSessionOrAcceptClientContext() {
        assertThrows(AccessDeniedException.class,
                () -> SaleController.page(request(UUID.randomUUID()), UUID.randomUUID()));
        assertThrows(AccessDeniedException.class,
                () -> SaleController.page(request(null), UUID.randomUUID()));
        assertThrows(AccessDeniedException.class,
                () -> SaleController.page(request(UUID.randomUUID()), null));
    }

    // Fixture chỉ kiểm tra binding HTTP, không giả lập authentication hay transaction.
    private static HttpServletRequest request(UUID serverPage) {
        HttpSession session = (HttpSession) Proxy.newProxyInstance(HttpSession.class.getClassLoader(),
                new Class<?>[]{HttpSession.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> "fixture-session";
                    case "getAttribute" -> serverPage;
                    default -> throw new AssertionError(method.getName());
                });
        return (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> {
                    assertEquals("getSession", method.getName());
                    assertEquals(false, args[0]);
                    return session;
                });
    }
}
