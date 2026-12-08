package cn.iocoder.yudao.module.education.framework.datapermission;

import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.sql.DataSource;
import java.sql.DriverManager;
import java.util.UUID;

/**
 * Opt-in execution of the same window/count/ACL cases against real MySQL.
 * Every case creates a fresh, retained synthetic schema on fixed localhost;
 * it never selects the business schema, reuses an existing schema or drops one.
 * Does not exercise live HTTP authentication or resolve real teaching assignments.
 */
@EnabledIfEnvironmentVariable(named = "EDU_WRONG_VIEW_MYSQL_TEST", matches = "1")
class EduWrongQuestionProjectionMysqlTest extends EduWrongQuestionProjectionIntegrationTest {
    private static final String SERVER = "jdbc:mysql://127.0.0.1:3306/";
    private static final String OPTIONS = "?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8"
            + "&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true&connectTimeout=5000&socketTimeout=30000";

    @Override
    protected DataSource createDataSource() throws Exception {
        String password = System.getenv("EDU_TEST_MYSQL_PASSWORD");
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Explicit MySQL test credentials are required");
        }
        String schema = "edu_wrong_view_test_" + UUID.randomUUID().toString().replace("-", "");
        String version;
        try (var connection = DriverManager.getConnection(SERVER + OPTIONS, "root", password)) {
            var metadata = connection.getMetaData();
            if (!"MySQL".equals(metadata.getDatabaseProductName()) || metadata.getDatabaseMajorVersion() < 8) {
                throw new IllegalStateException("This opt-in test requires local MySQL 8 or newer");
            }
            version = metadata.getDatabaseProductVersion();
            try (var statement = connection.createStatement()) {
                // No IF NOT EXISTS: a name collision must fail before writing fixtures.
                statement.execute("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            }
        }
        System.out.printf("WRONG_VIEW_MYSQL_FIXTURE schema=%s version=%s retained=true%n", schema, version);
        return new UnpooledDataSource("com.mysql.cj.jdbc.Driver", SERVER + schema + OPTIONS, "root", password);
    }

    @Override
    protected boolean retainFixture() {
        return true;
    }
}
