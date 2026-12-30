package io.github.asmitmans.iotbackend.integration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

public class DeviceFlowIT extends AbstractIntegrationTest {

    private String adminToken;

    private long modelId;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void setUpCatalog() {
        adminToken = loginToken(createAdmin());
        modelId = createDeviceModel(adminToken);
    }

    // ---------- provisioning: register -> enroll -> claim ----------

    @Test
    void provisioning_registerEnrollAndClaim_leavesTheDeviceActiveInTheAccount() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        assertThat(device.get("status").asString()).isEqualTo("UNCLAIMED");

        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));

        assertThat(apiKey).startsWith("iotdev_");
        JsonNode detail = body(get("/api/v1/devices/" + publicId(device), farm.ownerToken()));
        assertThat(detail.get("status").asString()).isEqualTo("ACTIVE");
    }

    @Test
    void claim_twice_returns409() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        claimDevice(serial(device));

        assertThat(postJson("/api/v1/devices/claim", null, Map.of("serialNumber", serial(device))))
            .hasStatus(HttpStatus.CONFLICT);
    }

    // ---------- device authentication (API key) ----------

    @Test
    void claimedDevice_authenticatesWithItsApiKey() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));

        assertThat(getAsDevice("/api/v1/devices/" + publicId(device) + "/config", apiKey)).hasStatusOk();
    }

    @Test
    void unknownOrMalformedApiKey_returns401() {
        String unknownKey = "iotdev_" + "0".repeat(64);

        assertThat(getAsDevice("/api/v1/devices/any/config", unknownKey)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(getAsDevice("/api/v1/devices/any/config", "iotdev_")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    // ---------- roles ----------

    @Test
    void registerDevice_asUser_returns403() {
        Owned farm = accountOwnedBy("alice");

        assertThat(postJson("/api/v1/devices", farm.ownerToken(), Map.of("deviceModelId", modelId)))
            .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void device_cannotUseUserEndpoints() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));

        assertThat(getAsDevice("/api/v1/devices", apiKey)).hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---------- isolation between accounts ----------

    @Test
    void userOfAnotherAccount_cannotSeeTheDevice() {
        Owned farm = accountOwnedBy("alice");
        Owned other = accountOwnedBy("bob");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));

        assertThat(get("/api/v1/devices/" + publicId(device), other.ownerToken())).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(body(get("/api/v1/devices", other.ownerToken())).get("content")).isEmpty();
    }

    @Test
    void enroll_ofADeviceAlreadyEnrolledElsewhere_returns409() {
        Owned farm = accountOwnedBy("alice");
        Owned other = accountOwnedBy("bob");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));

        assertThat(postJson("/api/v1/devices/enroll", other.ownerToken(),
                Map.of("serialNumber", serial(device), "name", "Stolen")))
            .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void enroll_afterTheClaimWindowExpired_isAllowedAgain() {
        Owned farm = accountOwnedBy("alice");
        Owned other = accountOwnedBy("bob");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        jdbcTemplate.update("UPDATE device_enrollment SET expires_at = now() - interval '1 minute' "
                + "WHERE device_id = (SELECT id FROM device WHERE serial_number = ?)", serial(device));

        assertThat(postJson("/api/v1/devices/claim", null, Map.of("serialNumber", serial(device))))
            .hasStatus(HttpStatus.CONFLICT);

        assertThat(postJson("/api/v1/devices/enroll", other.ownerToken(),
                Map.of("serialNumber", serial(device), "name", "Sensor")))
            .hasStatusOk();
    }

    // ---------- revocation ----------

    @Test
    void removedMember_cannotEnrollIntoTheAccount() {
        Owned farm = accountOwnedBy("alice");
        String bob = registerUser("bob");
        String bobToken = join(loginToken(bob), joinCode(farm)).get("token").asString();
        delete("/api/v1/accounts/" + farm.accountId() + "/members/" + bob, farm.ownerToken());
        JsonNode device = registerDevice(adminToken, modelId);

        assertThat(
                postJson("/api/v1/devices/enroll", bobToken, Map.of("serialNumber", serial(device), "name", "Sensor")))
            .hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---------- desired config (user side) ----------

    @Test
    void setDesiredConfig_leavesTheKeyPendingAndFlagsTheDevice() {
        Owned farm = accountOwnedBy("alice");
        String id = activeDeviceOf(farm);

        assertThat(putJson("/api/v1/devices/" + id + "/config", farm.ownerToken(),
                Map.of("desired", Map.of("interval", "60"))))
            .hasStatusOk();

        JsonNode status = body(get("/api/v1/devices/" + id + "/config/status", farm.ownerToken()));
        assertThat(status).hasSize(1);
        assertThat(status.get(0).get("key").asString()).isEqualTo("interval");
        assertThat(status.get(0).get("desiredValue").asString()).isEqualTo("60");
        assertThat(status.get(0).get("status").asString()).isEqualTo("PENDING");
        assertThat(body(get("/api/v1/devices/" + id, farm.ownerToken())).get("configPending").asBoolean()).isTrue();
    }

    @Test
    void setDesiredConfig_withEmptyMap_returns400() {
        Owned farm = accountOwnedBy("alice");
        String id = activeDeviceOf(farm);

        assertThat(putJson("/api/v1/devices/" + id + "/config", farm.ownerToken(), Map.of("desired", Map.of())))
            .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void ingest_afterDesiredConfigChanges_reportsConfigPending() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));
        assertThat(ingest(apiKey).get("configPending").asBoolean()).isFalse();

        assertThat(putJson("/api/v1/devices/" + publicId(device) + "/config", farm.ownerToken(),
                Map.of("desired", Map.of("interval", "60"))))
            .hasStatusOk();

        assertThat(ingest(apiKey).get("configPending").asBoolean()).isTrue();
    }

    @Test
    void reportState_afterACommandIsQueued_keepsCommandPending() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));
        assertThat(ingest(apiKey).get("commandPending").asBoolean()).isFalse();

        assertThat(postJson("/api/v1/devices/" + publicId(device) + "/commands", farm.ownerToken(),
                Map.of("type", "REBOOT")))
            .hasStatus(HttpStatus.ACCEPTED);
        assertThat(postJsonAsDevice("/api/v1/devices/" + publicId(device) + "/state", apiKey,
                Map.of("reported", Map.of("interval", "60"))))
            .hasStatusOk();

        assertThat(ingest(apiKey).get("commandPending").asBoolean()).isTrue();
    }

    @Test
    void reportState_clearsConfigPendingOnlyWhenNoKeyIsPending() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));
        String deviceUri = "/api/v1/devices/" + publicId(device);
        assertThat(putJson(deviceUri + "/config", farm.ownerToken(),
                Map.of("desired", Map.of("interval", "60", "threshold", "25"))))
            .hasStatusOk();

        assertThat(postJsonAsDevice(deviceUri + "/state", apiKey, Map.of("reported", Map.of("interval", "60"))))
            .hasStatusOk();
        assertThat(ingest(apiKey).get("configPending").asBoolean()).isTrue();

        assertThat(postJsonAsDevice(deviceUri + "/state", apiKey, Map.of("reported", Map.of("threshold", "25"))))
            .hasStatusOk();
        assertThat(ingest(apiKey).get("configPending").asBoolean()).isFalse();
    }

    @Test
    void reportState_whileTheUserChangesTheDesiredValue_doesNotOverwriteIt() throws Exception {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));
        String deviceUri = "/api/v1/devices/" + publicId(device);
        assertThat(putJson(deviceUri + "/config", farm.ownerToken(), Map.of("desired", Map.of("interval", "20"))))
            .hasStatusOk();

        try (Connection userChange = dataSource.getConnection();
                PreparedStatement lock = userChange
                    .prepareStatement("SELECT id FROM device WHERE public_id = ? FOR UPDATE");
                PreparedStatement update = userChange
                    .prepareStatement("UPDATE device_config SET desired_value = '22', status = 'PENDING' "
                            + "WHERE device_id = (SELECT id FROM device WHERE public_id = ?)")) {
            userChange.setAutoCommit(false);
            lock.setObject(1, UUID.fromString(publicId(device)));
            lock.executeQuery();
            update.setObject(1, UUID.fromString(publicId(device)));
            update.executeUpdate();

            CompletableFuture<MvcTestResult> report = CompletableFuture.supplyAsync(
                    () -> postJsonAsDevice(deviceUri + "/state", apiKey, Map.of("reported", Map.of("interval", "20"))));
            await().atMost(Duration.ofSeconds(2))
                .until(() -> jdbcTemplate.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted",
                        Integer.class) > 0);
            userChange.commit();

            assertThat(report.get(10, TimeUnit.SECONDS)).hasStatusOk();
        }

        JsonNode status = body(get(deviceUri + "/config/status", farm.ownerToken()));
        assertThat(status.get(0).get("desiredValue").asString()).isEqualTo("22");
    }

    @Test
    void getNextCommand_clearsCommandPendingOnlyWhenTheQueueIsEmpty() {
        Owned farm = accountOwnedBy("alice");
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(farm.ownerToken(), serial(device));
        String apiKey = claimDevice(serial(device));
        String commandsUri = "/api/v1/devices/" + publicId(device) + "/commands";
        assertThat(postJson(commandsUri, farm.ownerToken(), Map.of("type", "REBOOT"))).hasStatus(HttpStatus.ACCEPTED);
        assertThat(postJson(commandsUri, farm.ownerToken(), Map.of("type", "SET_TEMP"))).hasStatus(HttpStatus.ACCEPTED);

        assertThat(getAsDevice(commandsUri + "/next", apiKey)).hasStatusOk();
        assertThat(ingest(apiKey).get("commandPending").asBoolean()).isTrue();

        assertThat(getAsDevice(commandsUri + "/next", apiKey)).hasStatusOk();
        assertThat(ingest(apiKey).get("commandPending").asBoolean()).isFalse();
    }

    // ---------- commands (user side) ----------

    @Test
    void queueCommand_returns202AndFlagsTheDevice() {
        Owned farm = accountOwnedBy("alice");
        String id = activeDeviceOf(farm);

        assertThat(postJson("/api/v1/devices/" + id + "/commands", farm.ownerToken(), Map.of("type", "REBOOT")))
            .hasStatus(HttpStatus.ACCEPTED);

        assertThat(body(get("/api/v1/devices/" + id, farm.ownerToken())).get("commandPending").asBoolean()).isTrue();
    }

    @Test
    void queueCommand_asAdminForADeviceWithoutAccount_returns409() {
        JsonNode device = registerDevice(adminToken, modelId);

        assertThat(postJson("/api/v1/devices/" + publicId(device) + "/commands", adminToken, Map.of("type", "REBOOT")))
            .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void queueCommand_whenTheDeviceRowStaysLocked_returns409InsteadOfWaitingForever() throws Exception {
        Owned farm = accountOwnedBy("alice");
        String id = activeDeviceOf(farm);

        try (Connection connection = dataSource.getConnection();
                PreparedStatement lock = connection
                    .prepareStatement("SELECT id FROM device WHERE public_id = ? FOR UPDATE")) {
            connection.setAutoCommit(false);
            lock.setObject(1, UUID.fromString(id));
            lock.executeQuery();
            try {
                MvcTestResult result = CompletableFuture
                    .supplyAsync(() -> postJson("/api/v1/devices/" + id + "/commands", farm.ownerToken(),
                            Map.of("type", "REBOOT")))
                    .get(10, TimeUnit.SECONDS);
                assertThat(result).hasStatus(HttpStatus.CONFLICT);
            }
            finally {
                connection.rollback();
            }
        }

        assertThat(body(get("/api/v1/devices/" + id, farm.ownerToken())).get("commandPending").asBoolean()).isFalse();
    }

    // ---------- isolation for config and commands ----------

    @Test
    void userOfAnotherAccount_cannotConfigureOrCommandTheDevice() {
        Owned farm = accountOwnedBy("alice");
        Owned other = accountOwnedBy("bob");
        String id = activeDeviceOf(farm);

        assertThat(putJson("/api/v1/devices/" + id + "/config", other.ownerToken(),
                Map.of("desired", Map.of("interval", "60"))))
            .hasStatus(HttpStatus.NOT_FOUND);
        assertThat(get("/api/v1/devices/" + id + "/config/status", other.ownerToken())).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(postJson("/api/v1/devices/" + id + "/commands", other.ownerToken(), Map.of("type", "REBOOT")))
            .hasStatus(HttpStatus.NOT_FOUND);
    }

    // ---------- catalog ----------

    @Test
    void deleteDeviceModel_notInUse_returns204() {
        assertThat(delete("/api/v1/device-models/" + modelId, adminToken)).hasStatus(HttpStatus.NO_CONTENT);
    }

    @Test
    void deleteDeviceModel_usedByADevice_returns409() {
        registerDevice(adminToken, modelId);

        assertThat(delete("/api/v1/device-models/" + modelId, adminToken)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void updateDeviceModel_withAnUnknownCommandType_returns400AndChangesNothing() {
        String name = "Model " + UUID.randomUUID();
        MvcTestResult commandType = postJson("/api/v1/command-types", adminToken,
                Map.of("name", "CMD_" + UUID.randomUUID().toString().substring(0, 8)));
        assertThat(commandType).hasStatus(HttpStatus.CREATED);
        long commandTypeId = body(commandType).get("id").asLong();
        MvcTestResult model = postJson("/api/v1/device-models", adminToken,
                Map.of("name", name, "commandTypeIds", List.of(commandTypeId)));
        assertThat(model).hasStatus(HttpStatus.CREATED);
        String modelUri = "/api/v1/device-models/" + body(model).get("id").asLong();

        assertThat(putJson(modelUri, adminToken, Map.of("name", "Renamed", "commandTypeIds", List.of(999_999))))
            .hasStatus(HttpStatus.BAD_REQUEST);

        JsonNode stored = body(get(modelUri, adminToken));
        assertThat(stored.get("name").asString()).isEqualTo(name);
        assertThat(stored.get("commandTypes").size()).isEqualTo(1);
    }

    // ---------- helpers ----------

    /** Sends a measurement as the device; returns the body (status and pending flags). */
    private JsonNode ingest(String apiKey) {
        var result = postJsonAsDevice("/api/v1/ingest", apiKey,
                Map.of("recordedAt", Instant.now().toString(), "payload", "{\"temperature\":21}"));
        assertThat(result).hasStatusOk();
        return body(result);
    }

    /** Registers, enrolls into the account and claims a device; returns its publicId. */
    private String activeDeviceOf(Owned account) {
        JsonNode device = registerDevice(adminToken, modelId);
        enrollDevice(account.ownerToken(), serial(device));
        claimDevice(serial(device));
        return publicId(device);
    }

    private static String serial(JsonNode device) {
        return device.get("serialNumber").asString();
    }

    private static String publicId(JsonNode device) {
        return device.get("publicId").asString();
    }

}
