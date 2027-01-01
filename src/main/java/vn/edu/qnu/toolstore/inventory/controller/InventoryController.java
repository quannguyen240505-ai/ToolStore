package vn.edu.qnu.toolstore.inventory.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.service.InventoryQueryService;

@Controller
@RequestMapping("/inventory")
class InventoryController {

    private static final String PATH = "/inventory";
    private static final String TEMPLATE = "inventory/index";
    private final AccountAccessService access;
    private final InventoryQueryService queries;

    InventoryController(AccountAccessService access, InventoryQueryService queries) {
        this.access = access;
        this.queries = queries;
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
