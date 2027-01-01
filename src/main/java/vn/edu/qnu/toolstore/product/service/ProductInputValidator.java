package vn.edu.qnu.toolstore.product.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import vn.edu.qnu.toolstore.product.ProductStatus;
import vn.edu.qnu.toolstore.product.dto.EditProductCommand;
import vn.edu.qnu.toolstore.product.dto.NewProductCommand;

@Component
class ProductInputValidator {

    private static final Pattern SKU_PATTERN = Pattern.compile("^[A-Z0-9][A-Z0-9._-]{0,63}$");

    ValidatedCreate validateCreate(NewProductCommand cmd) {
        var errors = new LinkedHashMap<String, String>();
        var sku = normalizeSku(cmd == null ? null : cmd.sku(), errors);
        var common = validateCommon(
                cmd == null ? null : cmd.name(),
                cmd == null ? null : cmd.toolType(),
                cmd == null ? null : cmd.unit(),
                cmd == null ? null : cmd.usage(),
                cmd == null ? null : cmd.brand(),
                cmd == null ? null : cmd.description(),
                cmd == null ? null : cmd.dimension(),
                cmd == null ? null : cmd.specifications(),
                errors);
        var priceVnd = validatePositiveVnd(cmd == null ? null : cmd.initialPrice(), errors);
        var status = cmd == null ? null : cmd.status();
        if (status == null) {
            errors.put("status", "Vui lòng chọn trạng thái kinh doanh hợp lệ.");
        }
        if (cmd == null || cmd.image() == null || cmd.image().isEmpty()) {
            errors.put("image", "Hình ảnh sản phẩm là bắt buộc.");
        }
        rejectErrors(errors);
        return new ValidatedCreate(sku, common.name(), common.toolType(), common.unit(), common.usage(),
                common.brand(), common.description(), common.dimension(), common.specifications(),
                status, priceVnd);
    }

    ValidatedCommon validateEdit(EditProductCommand cmd) {
        var errors = new LinkedHashMap<String, String>();
        var common = validateCommon(
                cmd == null ? null : cmd.name(),
                cmd == null ? null : cmd.toolType(),
                cmd == null ? null : cmd.unit(),
                cmd == null ? null : cmd.usage(),
                cmd == null ? null : cmd.brand(),
                cmd == null ? null : cmd.description(),
                cmd == null ? null : cmd.dimension(),
                cmd == null ? null : cmd.specifications(),
                errors);
        rejectErrors(errors);
        return common;
    }

    static String canonicalSku(String raw) {
        return raw == null ? "" : raw.strip().toUpperCase(Locale.ROOT);
    }

    static void rejectErrors(Map<String, String> errors) {
        if (!errors.isEmpty()) {
            throw new ProductValidationException(errors);
        }
    }

    private static String normalizeSku(String raw, Map<String, String> errors) {
        var sku = canonicalSku(raw);
        if (sku.isEmpty()) {
            errors.put("sku", "Vui lòng nhập mã SKU.");
        } else if (!SKU_PATTERN.matcher(sku).matches()) {
            errors.put("sku", "SKU chỉ gồm chữ, số, dấu gạch ngang, gạch dưới hoặc dấu chấm (tối đa 64 ký tự).");
        }
        return sku;
    }

    private static ValidatedCommon validateCommon(String rawName, String rawToolType, String rawUnit, String rawUsage,
            String rawBrand, String rawDescription, String rawDimension, Map<String, String> rawSpecs,
            Map<String, String> errors) {
        var name = requireText(rawName, "name", "Vui lòng nhập tên sản phẩm.", 255, errors);
        var toolType = requireText(rawToolType, "toolType", "Vui lòng nhập loại dụng cụ.", 255, errors);
        var unit = requireText(rawUnit, "unit", "Vui lòng nhập đơn vị tính.", 255, errors);
        var usage = requireText(rawUsage, "usage", "Vui lòng nhập công dụng sản phẩm.", 255, errors);
        var brand = optionalText(rawBrand, "brand", 255, errors);
        var dimension = optionalText(rawDimension, "dimension", 255, errors);
        var description = optionalText(rawDescription, "description", 1000, errors);
        var specs = normalizeSpecs(rawSpecs, errors);
        return new ValidatedCommon(name, toolType, unit, usage, brand, description, dimension, specs);
    }

    private static long validatePositiveVnd(BigDecimal raw, Map<String, String> errors) {
        if (raw == null) {
            errors.put("initialPrice", "Giá ban đầu phải là số nguyên dương VND.");
            return 0L;
        }
        try {
            var normalized = raw.stripTrailingZeros();
            if (normalized.scale() > 0) {
                errors.put("initialPrice", "Giá ban đầu phải là số nguyên dương VND (không chứa phần thập phân).");
                return 0L;
            }
            long value = normalized.longValueExact();
            if (value <= 0) {
                errors.put("initialPrice", "Giá ban đầu phải là số nguyên dương VND.");
                return 0L;
            }
            return value;
        } catch (ArithmeticException ex) {
            errors.put("initialPrice", "Giá ban đầu vượt phạm vi cho phép.");
            return 0L;
        }
    }

    private static Map<String, String> normalizeSpecs(Map<String, String> rawSpecs, Map<String, String> errors) {
        var result = new LinkedHashMap<String, String>();
        if (rawSpecs == null) {
            return result;
        }
        for (var entry : rawSpecs.entrySet()) {
            var key = entry.getKey() == null ? "" : entry.getKey().strip();
            var val = entry.getValue() == null ? "" : entry.getValue().strip();
            if (key.isEmpty() && val.isEmpty()) {
                continue;
            }
            if (key.isEmpty() || val.isEmpty()) {
                errors.put("specifications", "Mỗi dòng thông số kỹ thuật cần đủ dạng 'Tên thông số: Giá trị'.");
                break;
            }
            if (key.codePointCount(0, key.length()) > 255 || val.codePointCount(0, val.length()) > 255) {
                errors.put("specifications", "Tên và giá trị thông số tối đa 255 ký tự.");
                break;
            }
            result.put(key, val);
        }
        return result;
    }

    private static String requireText(String raw, String field, String requiredMessage, int maxLen,
            Map<String, String> errors) {
        var value = raw == null ? "" : raw.strip();
        if (value.isEmpty()) {
            errors.put(field, requiredMessage);
        } else if (value.codePointCount(0, value.length()) > maxLen) {
            errors.put(field, "Trường này được nhập tối đa " + maxLen + " ký tự.");
        }
        return value;
    }

    private static String optionalText(String raw, String field, int maxLen, Map<String, String> errors) {
        if (raw == null) {
            return null;
        }
        var value = raw.strip();
        if (value.isEmpty()) {
            return null;
        }
        if (value.codePointCount(0, value.length()) > maxLen) {
            errors.put(field, "Trường này được nhập tối đa " + maxLen + " ký tự.");
        }
        return value;
    }

    record ValidatedCommon(String name, String toolType, String unit, String usage, String brand, String description,
            String dimension, Map<String, String> specifications) {
    }

    record ValidatedCreate(String sku, String name, String toolType, String unit, String usage, String brand,
            String description, String dimension, Map<String, String> specifications, ProductStatus status,
            long initialPriceVnd) {
    }
}
