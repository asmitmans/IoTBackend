package io.github.asmitmans.iotbackend.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

public class JwtPropertiesTest {

    private static final String SECRET_31_CHARS = "0123456789012345678901234567890";

    private static final String SECRET_32_CHARS = "01234567890123456789012345678901";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(TestConfig.class);

    @ParameterizedTest
    @ValueSource(strings = { "", SECRET_31_CHARS })
    void startup_withMissingOrShortSecret_fails(String secret) {
        runner.withPropertyValues("jwt.secret=" + secret).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining("secret");
        });
    }

    @Test
    void startup_withLongEnoughSecret_succeeds() {
        runner.withPropertyValues("jwt.secret=" + SECRET_32_CHARS).run(context -> assertThat(context).hasNotFailed());
    }

    @EnableConfigurationProperties(JwtProperties.class)
    static class TestConfig {

    }

}