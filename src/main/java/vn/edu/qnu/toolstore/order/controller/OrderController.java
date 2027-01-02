package vn.edu.qnu.toolstore.order.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.order.dto.OrderDetailView;
import vn.edu.qnu.toolstore.order.service.OrderQueryException;
import vn.edu.qnu.toolstore.order.service.OrderQueryService;

@Controller
@RequestMapping("/orders")
class OrderController {
    private final AccountAccessService access;
    private final OrderQueryService queries;

    OrderController(AccountAccessService access, OrderQueryService queries) {
        this.access = access;
        this.queries = queries;
    }

    @GetMapping
    String history(@RequestParam(defaultValue = "1") String page, Model model, HttpServletResponse response) {
        prepare(model, response);
        try {
            var result = queries.history(Integer.parseInt(page));
            int current = result.getNumber() + 1;
            model.addAttribute("rows", result.getContent());
            model.addAttribute("total", result.getTotalElements());
            model.addAttribute("currentPage", current);
            model.addAttribute("totalPages", Math.max(1, result.getTotalPages()));
            model.addAttribute("previousUrl", current > 1 ? "/orders?page=" + (current - 1) : null);
            model.addAttribute("nextUrl", result.hasNext() ? "/orders?page=" + (current + 1) : null);
        } catch (NumberFormatException ex) {
            error(model, response, HttpStatus.BAD_REQUEST, "Số trang không hợp lệ.");
        } catch (OrderQueryException ex) {
            queryError(model, response, ex);
        } catch (DataAccessException | TransactionException | IllegalStateException | ArithmeticException ex) {
            unavailable(model, response);
        }
        return "order/history";
    }

    @GetMapping("/{code}")
    String detail(@PathVariable String code, Model model, HttpServletResponse response) {
        prepare(model, response);
        try {
            model.addAttribute("order", queries.detail(code));
        } catch (OrderQueryException ex) {
            queryError(model, response, ex);
        } catch (DataAccessException | TransactionException | IllegalStateException | ArithmeticException ex) {
            unavailable(model, response);
        }
        // AccessDeniedException để Spring Security trả đúng HTTP 403 và trang lỗi dùng chung.
        return "order/detail";
    }

    @GetMapping("/lookup")
    String lookup(@RequestParam MultiValueMap<String, String> fields, Model model, HttpServletResponse response) {
        prepare(model, response);
        var values = fields.get("code");
        if (values == null && !fields.containsKey("submitted")) {
            return "order/lookup";
        }
        String code = values != null && values.size() == 1 ? values.getFirst() : null;
        model.addAttribute("code", code != null && code.length() <= 64 ? code : "");
        try {
            var result = queries.lookupByCode(code);
            model.addAttribute("order", result);
            model.addAttribute("fullDetail", result instanceof OrderDetailView);
        } catch (OrderQueryException ex) {
            queryError(model, response, ex);
        } catch (DataAccessException | TransactionException | IllegalStateException | ArithmeticException ex) {
            unavailable(model, response);
        }
        return "order/lookup";
    }

    private void prepare(Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        var account = access.requireRole(AccountRoles.MANAGER, AccountRoles.STAFF);
        model.addAttribute("role", account.role().getName());
        model.addAttribute("userName", account.fullName());
        model.addAttribute("links", AccountRoles.OWNER.equals(account.role())
                ? Map.of("products", "/products", "inventory", "/inventory", "account", "/account", "orders", "/orders")
                : Map.of("products", "/products", "inventory", "/inventory", "orders", "/orders"));
    }

    private static void queryError(Model model, HttpServletResponse response, OrderQueryException ex) {
        var status = switch (ex.reason()) {
            case INVALID_PAGE, INVALID_CODE -> HttpStatus.BAD_REQUEST;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case RATE_LIMIT -> HttpStatus.TOO_MANY_REQUESTS;
        };
        error(model, response, status, ex.getMessage());
    }

    private static void unavailable(Model model, HttpServletResponse response) {
        error(model, response, HttpStatus.SERVICE_UNAVAILABLE, "Không thể truy xuất dữ liệu đơn hàng. Vui lòng thử lại.");
    }

    private static void error(Model model, HttpServletResponse response, HttpStatus status, String message) {
        response.setStatus(status.value());
        model.addAttribute("queryError", message);
    }
}
