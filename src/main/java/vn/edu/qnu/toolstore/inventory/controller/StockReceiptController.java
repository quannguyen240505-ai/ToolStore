package vn.edu.qnu.toolstore.inventory.controller;

import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.salespointframework.catalog.Product.ProductIdentifier;
import org.springframework.dao.DataAccessException;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.inventory.InventoryProductLookup.ProductInfo;
import vn.edu.qnu.toolstore.inventory.domain.ReceiptState;
import vn.edu.qnu.toolstore.inventory.service.ReceiptException;
import vn.edu.qnu.toolstore.inventory.service.StockReceiptService;

@Controller
@RequestMapping("/inventory/receipts")
class StockReceiptController {

    private static final String PATH = "/inventory/receipts";
    private final AccountAccessService access;
    private final StockReceiptService receipts;

    StockReceiptController(AccountAccessService access, StockReceiptService receipts) {
        this.access = access;
        this.receipts = receipts;
    }

    @GetMapping
    String history(@RequestParam(defaultValue = "") String product, Model model, HttpServletResponse response) {
        layout(model, response);
        var products = receipts.listProducts();
        model.addAttribute("products", products);
        model.addAttribute("selectedProduct", product);
        model.addAttribute("receipts", receipts.findCompleted(product.isBlank() ? null : ProductIdentifier.of(product)));
        return "inventory/receipts/history";
    }

    /** Không tạo phiếu trong GET; người dùng chủ động tạo hoặc mở lại nháp. */
    @GetMapping("/new")
    String drafts(Model model, HttpServletResponse response) {
        layout(model, response);
        model.addAttribute("drafts", receipts.findDrafts());
        return "inventory/receipts/drafts";
    }

    @PostMapping
    String create(@RequestParam MultiValueMap<String, String> fields) {
        access.requireRole(AccountRoles.MANAGER);
        fieldsOnly(fields);
        return "redirect:" + PATH + "/" + receipts.createDraft().getId();
    }

    @GetMapping("/{id}")
    String detail(@PathVariable UUID id, @RequestParam(defaultValue = "") String keyword,
            Model model, HttpServletResponse response) {
        layout(model, response);
        var receipt = receipts.getReceipt(id);
        model.addAttribute("receipt", receipt);
        model.addAttribute("totalQuantity", receipt.getLines().stream().mapToLong(l -> l.getQuantity()).sum());
        if (receipt.getState() == ReceiptState.COMPLETED) {
            return "inventory/receipts/detail";
        }

        var products = receipts.listProducts();
        var productMap = new LinkedHashMap<String, ProductInfo>();
        products.forEach(p -> productMap.put(p.id().toString(), p));
        String search = keyword.strip().toLowerCase(java.util.Locale.ROOT);
        model.addAttribute("productMap", productMap);
        model.addAttribute("products", products.stream().filter(ProductInfo::active)
                .filter(p -> p.sku().toLowerCase(java.util.Locale.ROOT).contains(search)
                        || p.name().toLowerCase(java.util.Locale.ROOT).contains(search)).toList());
        model.addAttribute("keyword", keyword);
        return "inventory/receipts/draft";
    }

    @PostMapping("/{id}/add")
    String add(@PathVariable UUID id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return mutate(id, () -> {
            fieldsOnly(fields, "product", "quantity");
            receipts.addLine(id, product(fields), quantity(fields));
            return "Đã thêm sản phẩm vào phiếu.";
        }, model, response, redirect);
    }

    @PostMapping("/{id}/update")
    String update(@PathVariable UUID id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return mutate(id, () -> {
            fieldsOnly(fields, "product", "quantity");
            receipts.updateLine(id, product(fields), quantity(fields));
            return "Đã cập nhật số lượng.";
        }, model, response, redirect);
    }

    @PostMapping("/{id}/remove")
    String remove(@PathVariable UUID id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return mutate(id, () -> {
            fieldsOnly(fields, "product");
            receipts.removeLine(id, product(fields));
            return "Đã xóa dòng sản phẩm.";
        }, model, response, redirect);
    }

    @PostMapping("/{id}/note")
    String note(@PathVariable UUID id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return mutate(id, () -> {
            fieldsOnly(fields, "note");
            receipts.changeNote(id, field(fields, "note"));
            return "Đã lưu ghi chú.";
        }, model, response, redirect);
    }

    @PostMapping("/{id}/confirm")
    String confirm(@PathVariable UUID id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        return mutate(id, () -> {
            fieldsOnly(fields);
            var receipt = receipts.confirm(id);
            return "Phiếu nhập đã được ghi nhận: " + receipt.getReceiptCode();
        }, model, response, redirect);
    }

    @PostMapping("/{id}/cancel")
    String cancel(@PathVariable UUID id, @RequestParam MultiValueMap<String, String> fields,
            Model model, HttpServletResponse response, RedirectAttributes redirect) {
        access.requireRole(AccountRoles.MANAGER);
        try {
            fieldsOnly(fields);
            receipts.cancel(id);
            redirect.addFlashAttribute("successMessage", "Đã hủy phiếu nháp.");
            return "redirect:" + PATH + "/new";
        } catch (ReceiptException ex) {
            return mutationError(id, ex, model, response);
        } catch (DataAccessException | TransactionException ex) {
            return failure(id, model, response);
        }
    }

    private String mutate(UUID id, Supplier<String> action, Model model, HttpServletResponse response,
            RedirectAttributes redirect) {
        access.requireRole(AccountRoles.MANAGER);
        try {
            // Service trả kết quả sau khi commit. Không phát thông báo thành công trước đó.
            redirect.addFlashAttribute("successMessage", action.get());
            return "redirect:" + PATH + "/" + id;
        } catch (ReceiptException ex) {
            return mutationError(id, ex, model, response);
        } catch (DataAccessException | TransactionException ex) {
            return failure(id, model, response);
        }
    }

    private String mutationError(UUID id, ReceiptException ex, Model model, HttpServletResponse response) {
        if (ex.isMissing()) return businessError(ex, model, response);
        model.addAttribute("actionError", ex.getMessage());
        response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
        return detail(id, "", model, response);
    }

    private void layout(Model model, HttpServletResponse response) {
        var account = access.requireRole(AccountRoles.MANAGER);
        var links = new LinkedHashMap<String, String>();
        links.put("products", "/products");
        links.put("inventory", "/inventory");
        links.put("receipts", PATH);
        if (AccountRoles.OWNER.equals(account.role())) links.put("account", "/account");
        model.addAttribute("links", Map.copyOf(links));
        model.addAttribute("role", account.role().getName());
        model.addAttribute("userName", account.fullName());
        response.setHeader("Cache-Control", "no-store");
    }

    private static void fieldsOnly(MultiValueMap<String, String> fields, String... names) {
        var allowed = List.of(names);
        if (fields.keySet().stream().anyMatch(k -> !"_csrf".equals(k) && !allowed.contains(k))) {
            throw new ReceiptException("Yêu cầu có trường không hợp lệ.");
        }
    }

    private static String field(MultiValueMap<String, String> fields, String key) {
        var values = fields.get(key);
        if (values == null || values.size() != 1 || values.getFirst() == null) {
            throw new ReceiptException("Dữ liệu nhập không hợp lệ.");
        }
        return values.getFirst();
    }

    private static ProductIdentifier product(MultiValueMap<String, String> fields) {
        String value = field(fields, "product");
        if (value.isBlank() || value.length() > 255) throw new ReceiptException("Vui lòng chọn sản phẩm hợp lệ.");
        return ProductIdentifier.of(value);
    }

    private static int quantity(MultiValueMap<String, String> fields) {
        String value = field(fields, "quantity").strip();
        if (!value.matches("[0-9]{1,10}")) throw new ReceiptException("Số lượng nhập phải là số nguyên dương.");
        try {
            int qty = Integer.parseInt(value);
            if (qty <= 0) throw new ReceiptException("Số lượng nhập phải là số nguyên dương.");
            return qty;
        } catch (NumberFormatException ex) {
            throw new ReceiptException("Số lượng nhập vượt giới hạn.");
        }
    }

    @ExceptionHandler(ReceiptException.class)
    String businessError(ReceiptException ex, Model model, HttpServletResponse response) {
        response.setStatus(ex.isMissing() ? 404 : 400);
        model.addAttribute("message", ex.getMessage());
        response.setHeader("Cache-Control", "no-store");
        return "inventory/receipts/error";
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    String unavailable(Model model, HttpServletResponse response) {
        return failure(null, model, response);
    }

    private String failure(UUID id, Model model, HttpServletResponse response) {
        response.setStatus(503);
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("message", "Không thể xác nhận kết quả thao tác. Vui lòng tải lại phiếu để kiểm tra trạng thái trước khi thử lại.");
        model.addAttribute("retryUrl", id == null ? PATH : PATH + "/" + id);
        return "inventory/receipts/error";
    }
}
