package vn.edu.qnu.toolstore.product.controller;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.ui.Model;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.product.service.ProductValidationException;

final class ProductWebSupport {

    static final String PATH = "/products";

    private ProductWebSupport() {
    }

    static void populateLayout(Model model, AccountContext account) {
        model.addAttribute("userName", account.fullName());
        model.addAttribute("role", account.role().getName());
        model.addAttribute("canManage", AccountRoles.allows(account.role(), AccountRoles.MANAGER));
        model.addAttribute("links", linksFor(account));
    }

    static Map<String, String> linksFor(AccountContext account) {
        var links = new LinkedHashMap<String, String>();
        links.put("products", PATH);
        links.put("inventory", "/inventory");
        if (AccountRoles.OWNER.equals(account.role())) {
            links.put("account", "/account");
        }
        return Map.copyOf(links);
    }

    static Map<String, String> parseSpecificationsText(String raw) {
        var result = new LinkedHashMap<String, String>();
        if (raw == null || raw.isBlank()) {
            return result;
        }
        for (String line : raw.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            int colon = trimmed.indexOf(':');
            if (colon <= 0 || colon == trimmed.length() - 1) {
                throw new ProductValidationException(
                        Map.of("specifications", "Mỗi dòng thông số kỹ thuật cần dạng 'Tên thông số: Giá trị'."));
            }
            String key = trimmed.substring(0, colon).strip();
            String val = trimmed.substring(colon + 1).strip();
            if (key.isEmpty() || val.isEmpty()) {
                throw new ProductValidationException(
                        Map.of("specifications", "Mỗi dòng thông số kỹ thuật cần dạng 'Tên thông số: Giá trị'."));
            }
            result.put(key, val);
        }
        return result;
    }

    static String formatSpecificationsText(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        var lines = new StringBuilder();
        specs.forEach((key, value) -> {
            if (!lines.isEmpty()) {
                lines.append('\n');
            }
            lines.append(key).append(": ").append(value);
        });
        return lines.toString();
    }
}
