package vn.edu.qnu.toolstore.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class FoundationController {

    @GetMapping("/")
    String home() {
        return "foundation";
    }
}
