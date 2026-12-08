package cn.iocoder.yudao.module.education.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises Spring's real config loader with source profiles and synthetic private values.
 * Never reads the user's private file or starts datasource/model beans. */
class EduLocalConfigurationTest {
    @TempDir Path temporary;

    private StandardEnvironment environment(String profile, Path privateFile, Map<String, Object> overrides) {
        Path config = Path.of("../yudao-server/src/main/resources/application.yaml");
        if (!Files.exists(config)) config = Path.of("yudao-server/src/main/resources/application.yaml");
        var properties = new LinkedHashMap<String, Object>();
        properties.put("spring.config.location", config.toAbsolutePath().toUri().toString());
        properties.put("spring.profiles.active", profile);
        properties.put("EDU_PRIVATE_CONFIG", "optional:" + privateFile.toUri());
        properties.putAll(overrides);
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().addFirst(new MapPropertySource("synthetic-overrides", properties));
        ConfigDataEnvironmentPostProcessor.applyTo(environment);
        return environment;
    }

    @ParameterizedTest
    @ValueSource(strings = {"local", "dev"})
    void externalImportPreservesSpecialCharactersAndSeparatesProfiles(String profile) throws Exception {
        Path file = temporary.resolve("application-private.yaml");
        String secret = "synthetic:中文# with 'quote' and \\slash";
        Files.writeString(file, "EDU_BASE_MYBATIS_PLUS_ENCRYPTOR_PASSWORD: '" + secret.replace("'", "''") + "'\n"
                + "EDU_LOCAL_SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD: local-fixture\n"
                + "EDU_DEV_SPRING_DATASOURCE_DYNAMIC_DATASOURCE_MASTER_PASSWORD: dev-fixture\n");
        var environment = environment(profile, file, Map.of());
        assertThat(environment.getProperty("mybatis-plus.encryptor.password")).isEqualTo(secret);
        assertThat(environment.getProperty("spring.datasource.dynamic.datasource.master.password"))
                .isEqualTo(profile + "-fixture");
    }

    @Test
    void runtimeOverrideTakesPrecedenceOverPrivateFile() throws Exception {
        Path file = temporary.resolve("application-private.yaml");
        Files.writeString(file, "EDU_BASE_MYBATIS_PLUS_ENCRYPTOR_PASSWORD: private-fixture\n");
        var environment = environment("local", file, Map.of("EDU_BASE_MYBATIS_PLUS_ENCRYPTOR_PASSWORD", "runtime-fixture"));
        assertThat(environment.getProperty("mybatis-plus.encryptor.password")).isEqualTo("runtime-fixture");
    }

    @Test
    void freshCheckoutHasNoEmbeddedCredentialFallback() {
        var environment = environment("local", temporary.resolve("absent.yaml"), Map.of());
        assertThat(environment.getProperty("mybatis-plus.encryptor.password")).isEmpty();
        assertThat(environment.getProperty("spring.datasource.dynamic.datasource.master.password")).isEmpty();
        assertThat(environment.getProperty("justauth.type.DINGTALK_V2.client-secret")).isEmpty();
    }
}
