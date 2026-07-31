package com.medicinesystem.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class DatabaseMigrationRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DatabaseMigrationRunner.class);
    private final JdbcTemplate jdbcTemplate;

    public DatabaseMigrationRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        migratePayOrder();
        migratePasswordColumn();
        repairOrphanedDiagnoses();
        migrateMissingIndexes();
    }

    private void migratePasswordColumn() {
        tryAddColumn("user_health_profile", "password", "VARCHAR(256) NULL COMMENT 'BCrypt hashed password' AFTER role");
    }

    private void migratePayOrder() {
        tryAddColumn("pay_order", "diagnosis_request_id", "BIGINT NULL AFTER user_id");
        tryAddColumn("pay_order", "description", "VARCHAR(256) NULL AFTER status");
        tryAddIndex("pay_order", "idx_diag_req", "diagnosis_request_id");
        try {
            jdbcTemplate.execute("ALTER TABLE pay_order ADD CONSTRAINT fk_pay_diagnosis FOREIGN KEY (diagnosis_request_id) REFERENCES diagnosis_request (id)");
        } catch (Exception e) {
            log.info("FK fk_pay_diagnosis already exists or cannot be added: {}", e.getMessage());
        }
    }

    private void repairOrphanedDiagnoses() {
        try {
            var orphans = jdbcTemplate.queryForList(
                "SELECT dr.id, dr.user_id FROM diagnosis_request dr " +
                "LEFT JOIN pay_order po ON po.diagnosis_request_id = dr.id " +
                "WHERE dr.status = 'APPROVED_BY_DOCTOR' AND po.id IS NULL"
            );
            if (orphans.isEmpty()) {
                log.info("No orphaned APPROVED_BY_DOCTOR diagnoses need repair");
                return;
            }
            log.info("Found {} orphaned APPROVED_BY_DOCTOR diagnoses without pay_orders, repairing...", orphans.size());
            for (var row : orphans) {
                Number drId = (Number) row.get("id");
                String userId = (String) row.get("user_id");
                long amountCent = 5000;
                String desc = "在线问诊费用 - 诊单 #" + drId;
                String prepayId = "wx" + java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 28);
                String payload = "{\"prepay_id\":\"" + prepayId + "\",\"trade_type\":\"JSAPI\",\"amount_cent\":" + amountCent + ",\"description\":\"" + desc + "\",\"diagnosis_request_id\":" + drId + "}";
                jdbcTemplate.update(
                    "INSERT INTO pay_order (user_id, diagnosis_request_id, amount_cent, currency, status, description, gateway_payload_json) VALUES (?, ?, ?, 'CNY', 'CREATED', ?, ?)",
                    userId, drId.longValue(), amountCent, desc, payload
                );
                log.info("  Created pay_order for diagnosis_request #{} (user={}, amount={}元)", drId, userId, amountCent / 100);
            }
        } catch (Exception e) {
            log.error("Failed to repair orphaned diagnoses: {}", e.getMessage(), e);
        }
    }

    private void tryAddColumn(String table, String column, String definition) {
        try {
            jdbcTemplate.execute(String.format("ALTER TABLE %s ADD COLUMN %s %s", table, column, definition));
            log.info("Added column {}.{}", table, column);
        } catch (Exception e) {
            log.info("Column {}.{} already exists or could not be added: {}", table, column, e.getMessage());
        }
    }

    private void tryAddIndex(String table, String indexName, String column) {
        try {
            jdbcTemplate.execute(String.format("ALTER TABLE %s ADD INDEX %s (%s)", table, indexName, column));
            log.info("Added index {} on {}.{}", indexName, table, column);
        } catch (Exception e) {
            log.info("Index {} already exists: {}", indexName, e.getMessage());
        }
    }

    private void tryAddCompositeIndex(String table, String indexName, String columns) {
        try {
            jdbcTemplate.execute(String.format("ALTER TABLE %s ADD INDEX %s (%s)", table, indexName, columns));
            log.info("Added composite index {} on {}({})", indexName, table, columns);
        } catch (Exception e) {
            log.info("Composite index {} already exists: {}", indexName, e.getMessage());
        }
    }

    private void migrateMissingIndexes() {
        tryAddCompositeIndex("kb_article", "idx_status_created", "status, created_at");
        tryAddIndex("prescription_template", "idx_status", "status");
        tryAddIndex("diagnosis_request", "idx_user", "user_id");
        tryAddCompositeIndex("diagnosis_request", "idx_user_status", "user_id, status");
    }
}
