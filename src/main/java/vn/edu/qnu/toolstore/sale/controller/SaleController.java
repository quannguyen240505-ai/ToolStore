package vn.edu.qnu.toolstore.sale.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.TransactionException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import vn.edu.qnu.toolstore.account.AccountAccessService;
import vn.edu.qnu.toolstore.account.AccountContext;
import vn.edu.qnu.toolstore.account.AccountRoles;
import vn.edu.qnu.toolstore.product.ProductCatalogService;
import vn.edu.qnu.toolstore.sale.domain.*;
import vn.edu.qnu.toolstore.sale.service.CheckoutService;

/** Điều phối web MC-SALE-01–07; không bao transaction ngoài T1/T2, không nhận giá hay owner từ client. */
@Controller
@RequestMapping("/sale")
class SaleController {
    private static final String PAGE_KEY = SaleController.class.getName() + ".page";
    private final AccountAccessService access;
    private final CheckoutService checkout;
    private final ProductCatalogService catalog;

    SaleController(AccountAccessService access, CheckoutService checkout, ProductCatalogService catalog) {
        this.access = access;
        this.checkout = checkout;
        this.catalog = catalog;
    }

    @PostMapping("/prepare")
    String prepare(HttpServletRequest request, RedirectAttributes redirect) {
        var ctx = staff();
        var session = request.getSession(false);
        if (session == null) throw new AccessDeniedException("Phiên không hợp lệ");
        var id = UUID.randomUUID();
        session.setAttribute(PAGE_KEY, id);
        return forward(checkout.prepare(ctx, new CheckoutPage(session.getId(), id), null), id, redirect, false);
    }

    @PostMapping("/start")
    String start(@RequestParam UUID pageId, @RequestParam UUID previewId,
            HttpServletRequest request, RedirectAttributes redirect) {
        var ctx = staff();
        return forward(checkout.start(ctx, page(request, pageId), new ConfirmTotal(previewId)), pageId, redirect, true);
    }

    @GetMapping("/checkout")
    String paymentPage(@RequestParam UUID pageId, @RequestParam UUID attemptId, HttpServletRequest request,
            HttpServletResponse response, Model model, RedirectAttributes redirect) {
        var ctx = staff();
        var prepared = checkout.prepare(ctx, page(request, pageId), attemptId);
        if (prepared.kind() != CheckoutPreparation.Kind.OPEN
                || !prepared.checkout().attemptId().equals(attemptId)) {
            return forward(prepared, pageId, redirect, false);
        }
        return renderCheckout(ctx, prepared.checkout(), pageId, null, model, response);
    }

    @PostMapping("/method")
    String method(@RequestParam UUID pageId, @RequestParam UUID attemptId, @RequestParam PaymentKind method,
            HttpServletRequest request, RedirectAttributes redirect) {
        var ctx = staff();
        checkout.payment(ctx, page(request, pageId), PaymentCommand.select(attemptId, method));
        return redirectCheckout(pageId, attemptId, redirect);
    }

    @PostMapping("/cash")
    String cash(@RequestParam UUID pageId, @RequestParam UUID attemptId, @RequestParam(defaultValue = "") String cashText,
            HttpServletRequest request, HttpServletResponse response, Model model) {
        var ctx = staff();
        var view = checkout.payment(ctx, page(request, pageId), PaymentCommand.submit(attemptId, PaymentInput.cash(cashText)));
        return renderCheckout(ctx, view, pageId, cashText, model, response);
    }

    @PostMapping("/transfer")
    String transfer(@RequestParam UUID pageId, @RequestParam UUID attemptId, HttpServletRequest request,
            HttpServletResponse response, Model model, RedirectAttributes redirect) {
        var ctx = staff();
        var view = checkout.payment(ctx, page(request, pageId), PaymentCommand.submit(attemptId, PaymentInput.transfer()));
        if (view.state() == CheckoutState.ENDED) {
            redirect.addFlashAttribute("endReason", view.validationError());
            return redirectResult(attemptId, redirect);
        }
        return renderCheckout(ctx, view, pageId, null, model, response);
    }

    @PostMapping("/confirm")
    String confirm(@RequestParam UUID pageId, @RequestParam UUID attemptId, HttpServletRequest request,
            RedirectAttributes redirect) {
        var ctx = staff();
        // T1 chỉ nhận lần đầu; kết quả PROCESSING/COMPLETED/FAILED được tra lại an toàn.
        checkout.confirm(ctx, page(request, pageId), attemptId);
        return redirectResult(attemptId, redirect);
    }

    @PostMapping("/end")
    String end(@RequestParam UUID pageId, @RequestParam UUID attemptId,
            HttpServletRequest request, RedirectAttributes redirect) {
        checkout.end(staff(), page(request, pageId), attemptId);
        redirect.addFlashAttribute("problem", "Đã kết thúc lượt thanh toán. Giỏ hàng được giữ nguyên.");
        redirect.addFlashAttribute("noticeKind", "success");
        return "redirect:/cart";
    }

    @GetMapping("/result")
    String result(@RequestParam UUID attemptId, HttpServletResponse response, Model model) {
        var ctx = staff();
        layout(ctx, model, response);
        var result = checkout.result(ctx, attemptId);
        var details = checkout.resultDetails(ctx, attemptId);
        model.addAttribute("result", result);
        model.addAttribute("payment", details.payment());
        model.addAttribute("totalVnd", details.totalVnd());
        return "sale/result";
    }

    private String forward(CheckoutPreparation prepared, UUID pageId, RedirectAttributes redirect, boolean recheck) {
        return switch (prepared.kind()) {
            case PREVIEW -> {
                redirect.addFlashAttribute("previewCart", prepared.cart());
                redirect.addFlashAttribute("previewId", prepared.previewId());
                redirect.addFlashAttribute("previewPageId", pageId);
                if (recheck || !prepared.cart().eligible()) {
                    redirect.addFlashAttribute("problem", "Giỏ hàng hoặc giá/tồn cần kiểm tra lại trước khi xác nhận.");
                    redirect.addFlashAttribute("noticeKind", "danger");
                }
                yield "redirect:/cart";
            }
            case OPEN -> redirectCheckout(pageId, prepared.checkout().attemptId(), redirect);
            case ACCEPTED_STATUS -> redirectResult(prepared.result().getAttemptId(), redirect);
        };
    }

    private String renderCheckout(AccountContext ctx, CheckoutView view, UUID pageId, String cashText,
            Model model, HttpServletResponse response) {
        layout(ctx, model, response);
        model.addAttribute("checkout", view);
        model.addAttribute("pageId", pageId);
        model.addAttribute("isCash", view.selectedMethod() == PaymentKind.CASH);
        model.addAttribute("isTransfer", view.selectedMethod() == PaymentKind.BANK_TRANSFER);
        model.addAttribute("cashInput", cashText != null ? cashText :
                view.payment() != null && view.payment().getMethod() == PaymentKind.CASH
                        ? String.valueOf(view.payment().getCashGivenVnd()) : "");
        model.addAttribute("itemCount", view.lines().stream().mapToLong(CheckoutLine::getQuantity).sum());
        var names = new LinkedHashMap<String, String>();
        for (var line : view.lines()) {
            // Chỉ lấy tên để hiển thị; không thay giá giữ hoặc quyết định giao dịch.
            try {
                names.put(line.getProductId().toString(), catalog.getSaleProduct(line.getProductId(), view.confirmedAt()).name());
            } catch (vn.edu.qnu.toolstore.product.ProductNotFoundException ex) {
                names.put(line.getProductId().toString(), line.getSku());
            }
        }
        model.addAttribute("productNames", names);
        return "sale/checkout";
    }

    private AccountContext staff() { return access.requireRole(AccountRoles.STAFF); }

    static CheckoutPage page(HttpServletRequest request, UUID supplied) {
        var session = request.getSession(false);
        if (session == null || supplied == null || !supplied.equals(session.getAttribute(PAGE_KEY))) {
            throw new AccessDeniedException("Trang thanh toán không còn hợp lệ");
        }
        return new CheckoutPage(session.getId(), supplied);
    }

    private static String redirectCheckout(UUID pageId, UUID attemptId, RedirectAttributes redirect) {
        redirect.addAttribute("pageId", pageId);
        redirect.addAttribute("attemptId", attemptId);
        return "redirect:/sale/checkout";
    }

    private static String redirectResult(UUID attemptId, RedirectAttributes redirect) {
        redirect.addAttribute("attemptId", attemptId);
        return "redirect:/sale/result";
    }

    private static void layout(AccountContext ctx, Model model, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("role", ctx.role().getName());
        model.addAttribute("userName", ctx.fullName());
        model.addAttribute("links", Map.of("cart", "/cart", "products", "/products", "inventory", "/inventory"));
        model.addAttribute("live", true);
    }

    @ExceptionHandler({IllegalStateException.class, IllegalArgumentException.class,
            DataAccessException.class, TransactionException.class})
    String unavailable(HttpServletResponse response, Model model) {
        layout(staff(), model, response);
        response.setStatus(409);
        return "sale/unavailable";
    }
}
