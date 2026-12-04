package kz.edu.sdu.advisor.config;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileConfigurationPolicyTest {

    @Test
    void defaultProfile_shouldUseSqliteByDefault() throws Exception {
        Properties properties = load("application.properties");

        assertThat(properties.getProperty("spring.datasource.url")).startsWith("jdbc:sqlite:");
        assertThat(properties.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.sqlite.JDBC");
        assertThat(properties.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("update");
    }

    @Test
    void dockerProfile_shouldUsePostgresWithFlywayValidate() throws Exception {
        Properties properties = load("application-docker.properties");

        assertThat(properties.getProperty("spring.datasource.url")).contains("jdbc:postgresql://");
        assertThat(properties.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.postgresql.Driver");
        assertThat(properties.getProperty("spring.jpa.database-platform")).isEqualTo("org.hibernate.dialect.PostgreSQLDialect");
        assertThat(properties.getProperty("spring.flyway.enabled")).isEqualTo("true");
        assertThat(properties.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    }

    @Test
    void testProfile_shouldUseInMemoryH2PostgresModeWithFlyway() throws Exception {
        Properties properties = load("application-test.properties");

        assertThat(properties.getProperty("spring.datasource.url")).startsWith("jdbc:h2:mem:advisortest");
        assertThat(properties.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.h2.Driver");
        assertThat(properties.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(properties.getProperty("spring.flyway.enabled")).isEqualTo("true");
    }

    private Properties load(String resourceName) throws Exception {
        try (InputStream inputStream = getClass().getClassLoader().getResourceAsStream(resourceName)) {
            assertThat(inputStream).as("Resource '%s' should be present on classpath", resourceName).isNotNull();
            Properties properties = new Properties();
            properties.load(inputStream);
            return properties;
        }
    }
}
