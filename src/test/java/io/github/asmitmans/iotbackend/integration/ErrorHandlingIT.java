package io.github.asmitmans.iotbackend.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class ErrorHandlingIT extends AbstractIntegrationTest {

    @Test
    void malformedJson_returns400InTheApiErrorFormat() {
        MvcTestResult result = mvc.post()
            .uri("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\": ")
            .exchange();

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        JsonNode error = body(result);
        assertThat(error.get("status").asInt()).isEqualTo(400);
        assertThat(error.get("error").asString()).isEqualTo("Bad Request");
        assertThat(error.get("message").asString()).isNotBlank();
        assertThat(error.get("path").asString()).isEqualTo("/api/v1/auth/login");
    }

    @Test
    void malformedUuidInThePath_returns400() {
        assertThat(get("/api/v1/devices/not-a-uuid", userToken())).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void missingRequiredParameter_returns400() {
        assertThat(get("/api/v1/measurements", userToken())).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownPath_returns404() {
        assertThat(get("/api/v1/does-not-exist", userToken())).hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void unsupportedMethod_returns405AndTellsWhichOnesAreAllowed() {
        MvcTestResult result = delete("/api/v1/devices", userToken());

        assertThat(result).hasStatus(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(result.getResponse().getHeader(HttpHeaders.ALLOW)).contains("GET", "POST");
    }

    @Test
    void invalidField_returns400NamingTheField() {
        MvcTestResult result = postJson("/api/v1/users", null,
                Map.of("username", uniqueUsername("alice"), "password", "short"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(body(result).get("message").asString()).isEqualTo("Validation failed");
        assertThat(body(result).get("errors").has("password")).isTrue();
    }

    @Test
    void tooLongField_returns400NamingTheField() {
        MvcTestResult result = postJson("/api/v1/users", null,
                Map.of("username", uniqueUsername("alice"), "password", PASSWORD, "alias", "a".repeat(21)));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(body(result).get("errors").has("alias")).isTrue();
    }

    @Test
    void unknownCatalogValue_returns400NamingTheField() {
        MvcTestResult result = postJson("/api/v1/measurement-types", loginToken(createAdmin()),
                Map.of("name", "Temperature", "category", "OTHER", "dataType", "DOUBLE"));

        assertThat(result).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(body(result).get("errors").has("category")).isTrue();
    }

    private String userToken() {
        return loginToken(registerUser("alice"));
    }

}