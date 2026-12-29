package vn.edu.qnu.toolstore.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class StoreTimeConfiguration {

    public static final ZoneId STORE_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Bean
    Clock toolStoreClock() {
        return Clock.system(STORE_ZONE);
    }
}
