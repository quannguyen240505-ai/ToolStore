package vn.edu.qnu.toolstore;

import java.util.TimeZone;
import org.salespointframework.EnableSalespoint;
import org.springframework.boot.SpringApplication;

@EnableSalespoint
public class ToolStoreApplication {

    public static void main(String[] args) {
        // Salespoint BusinessTime reads LocalDateTime; use the store's timezone.
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        SpringApplication.run(ToolStoreApplication.class, args);
    }
}
