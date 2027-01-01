package vn.edu.qnu.toolstore.inventory.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.service.InventoryQueryService;
import vn.edu.qnu.toolstore.inventory.service.InventoryService;
import vn.edu.qnu.toolstore.inventory.service.InventoryThresholdException;

@Controller
@RequestMapping("/inventory")
class InventoryController {

    private static final String PATH = "/inventory";
    private static final String TEMPLATE = "inventory/index";
    private final AccountAccessService access;
    private final InventoryQueryService queries;
    private final InventoryService inventory;

    InventoryController(AccountAccessService access, InventoryQueryService queries, InventoryService inventory) {
        this.access = access;
        this.queries = queries;
        this.inventory = inventory;
    }

    @GetMapping
    String list(@RequestParam(defaultValue = "all") String view,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "1") int page, Model model, HttpServletResponse response) {
        if (!"all".equals(view) && !"alert".equals(view) || page < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tham số truy vấn tồn kho không hợp lệ.");
        }

        boolean alerts = "alert".equals(view);
        var account = alerts ? access.requireRole(AccountRoles.MANAGER)
                : access.requireRole(AccountRoles.MANAGER, AccountRoles.STAFF);
        var links = new LinkedHashMap<String, String>();
        links.put("products", "/products");
        links.put("inventory", PATH);
        if (AccountRoles.OWNER.equals(account.role())) {
            links.put("account", "/account");
        }
        model.addAttribute("links", Map.copyOf(links));
        model.addAttribute("role", account.role().getName());
        model.addAttribute("userName", account.fullName());
        model.addAttribute("view", view);
        model.addAttribute("keyword", keyword);
        model.addAttribute("inventoryUrl", PATH);
        if (AccountRoles.allows(account.role(), AccountRoles.MANAGER)) {
            model.addAttribute("receiveUrl", "/inventory/receipts/new");
        }
        response.setHeader("Cache-Control", "no-store");

        try {
            var result = queries.page(keyword, alerts, page);
            model.addAttribute("rows", result.rows());
            model.addAttribute("allCount", result.allCount());
            model.addAttribute("alertCount", result.alertCount());
            model.addAttribute("currentPage", result.current());
            model.addAttribute("totalPages", result.total());
            model.addAttribute("previousUrl", result.current() > 1
                    ? pageUrl(view, keyword, result.current() - 1) : null);
            model.addAttribute("nextUrl", result.current() < result.total()
                    ? pageUrl(view, keyword, result.current() + 1) : null);
        } catch (DataAccessException | TransactionException ex) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            model.addAttribute("loadError", "Không thể truy xuất dữ liệu tồn kho. Vui lòng thử lại.");
        }
        return TEMPLATE;
    }

    @PostMapping("/{id}/threshold")
    String changeThreshold(@PathVariable String id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        access.requireRole(AccountRoles.MANAGER);
        var pid = ProductIdentifier.of(id);
        Integer value = parseThreshold(fields);
        if (value == null) {
            return thresholdError(pid, HttpStatus.BAD_REQUEST,
                    "Ngưỡng cảnh báo phải là số nguyên từ 0 đến 2147483647. Vui lòng nhập lại.",
                    model, response);
        }
        try {
            inventory.changeThreshold(pid, value);
        } catch (InventoryThresholdException ex) {
            var status = switch (ex.reason()) {
                case INVALID_VALUE -> HttpStatus.BAD_REQUEST;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INACTIVE -> HttpStatus.CONFLICT;
            };
            return thresholdError(pid, status, ex.getMessage(), model, response);
        } catch (DataAccessException | TransactionException ex) {
            model.addAttribute("writeError", true);
            return unavailable(response);
        }
        // Chỉ báo thành công sau khi Transaction của Service đã commit.
        redirect.addFlashAttribute("successMessage", "Đã cập nhật ngưỡng cảnh báo.");
        return "redirect:" + PATH;
    }

    private String thresholdError(ProductIdentifier pid, HttpStatus status, String message,
            Model model, HttpServletResponse response) {
        String keyword = "";
        if (status != HttpStatus.NOT_FOUND) {
            try {
                keyword = queries.findStock(pid).sku();
            } catch (NoSuchElementException ex) {
                // Sản phẩm không còn tồn tại; hiển thị danh sách thay vì dữ liệu cũ.
            }
        }
        response.setStatus(status.value());
        model.addAttribute("actionError", message);
        String template = list("all", keyword, 1, model, response);
        if (status == HttpStatus.BAD_REQUEST && model.getAttribute("rows") instanceof List<?> rows) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) instanceof InventoryQueryService.StockRow row
                        && pid.equals(row.productId()) && row.thresholdUrl() != null) {
                    model.addAttribute("retryThresholdId", "stock-threshold-" + i);
                    break;
                }
            }
        }
        return template;
    }

    private static Integer parseThreshold(MultiValueMap<String, String> fields) {
        // Chỉ nhận đúng một giá trị; không cho phía Client gửi quantity, updatedAt hoặc trường khác.
        if (fields.keySet().stream().anyMatch(key -> !"value".equals(key) && !"_csrf".equals(key))
                || fields.get("value") == null || fields.get("value").size() != 1) {
            return null;
        }
        String raw = fields.getFirst("value");
        if (raw == null || !raw.strip().matches("[0-9]{1,10}")) {
            return null;
        }
        try {
            return Integer.valueOf(raw.strip());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String pageUrl(String view, String keyword, int page) {
        return UriComponentsBuilder.fromPath(PATH)
                .queryParam("view", "{view}")
                .queryParam("keyword", "{keyword}")
                .queryParam("page", page)
                .encode().buildAndExpand(view, keyword).toUriString();
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    String unavailable(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader("Cache-Control", "no-store");
        return "inventory/unavailable";
    }
}
