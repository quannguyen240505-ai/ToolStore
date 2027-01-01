package vn.edu.qnu.toolstore.account.controller;

import org.springframework.boot.webmvc.autoconfigure.error.BasicErrorController;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import vn.edu.qnu.toolstore.account.security.AccountSession;

/** Chỉ cung cấp trạng thái hiển thị cho Error View của Spring Boot, không kiểm tra hoặc cấp quyền. */
@ControllerAdvice(assignableTypes = BasicErrorController.class)
class ErrorPageModel {

    @ModelAttribute("toolstoreSignedIn")
    boolean signedIn() {
        return AccountSession.hasAccountPrincipal();
    }
}
