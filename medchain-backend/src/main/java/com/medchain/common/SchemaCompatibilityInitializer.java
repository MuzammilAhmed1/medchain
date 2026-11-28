package com.medchain.common;

import com.medchain.notification.Notification;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * Ensures PostgreSQL enum CHECK constraints created by older Hibernate schema
 * generations stay compatible when new enum values are introduced under
 * {@code spring.jpa.hibernate.ddl-auto=update}.
 */
@Component
@Order(1)
@RequiredArgsConstructor
@Slf4j
public class SchemaCompatibilityInitializer implements ApplicationRunner {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("postgresql")) {
                return;
            }
        } catch (Exception e) {
            log.warn("Skipping schema compatibility check (unable to inspect database metadata): {}", e.getMessage());
            return;
        }

        try {
            String allowedTypes = Arrays.stream(Notification.NotificationType.values())
                    .map(t -> "'" + t.name() + "'")
                    .collect(Collectors.joining(", "));
            jdbcTemplate.execute("ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_notification_type_check");
            jdbcTemplate.execute("ALTER TABLE notifications ADD CONSTRAINT notifications_notification_type_check CHECK (notification_type IN (" + allowedTypes + "))");
            log.info("Verified notifications_notification_type_check constraint includes all {} enum values.",
                    Notification.NotificationType.values().length);
        } catch (Exception e) {
            log.warn("Could not update notifications_notification_type_check constraint: {}", e.getMessage());
        }
    }
}
