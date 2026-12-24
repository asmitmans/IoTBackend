package io.github.asmitmans.iotbackend.integration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

public class AccountFlowIT extends AbstractIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    // ---------- create ----------

    @Test
    void createAccount_makesTheCreatorItsOwner() {
        String alice = registerUser("alice");
        JsonNode account = createAccount(loginToken(alice), "Farm");

        JsonNode mine = body(get("/api/v1/accounts/mine", account.get("token").asString()));

        assertThat(mine).hasSize(1);
        assertThat(mine.get(0).get("publicId").asString()).isEqualTo(account.get("publicId").asString());
        assertThat(mine.get(0).get("accountRole").asString()).isEqualTo("OWNER");
    }

    @Test
    void createSecondAccount_returnsATokenScopedToTheNewAccount() {
        String token = loginToken(registerUser("alice"));
        String farmToken = createAccount(token, "Farm").get("token").asString();
        String homeToken = createAccount(token, "Home").get("token").asString();

        assertThat(postJson("/api/v1/locations", homeToken, Map.of("name", "Barn"))).hasStatus(HttpStatus.CREATED);
        assertThat(body(get("/api/v1/locations", farmToken))).isEmpty();
    }

    // ---------- invite and join ----------

    @Test
    void joinWithCode_addsTheUserAsMember() {
        Owned farm = accountOwnedBy("alice");
        String bob = registerUser("bob");

        JsonNode joined = join(loginToken(bob), joinCode(farm));

        assertThat(joined.get("publicId").asString()).isEqualTo(farm.accountId());
        JsonNode mine = body(get("/api/v1/accounts/mine", joined.get("token").asString()));
        assertThat(mine.get(0).get("accountRole").asString()).isEqualTo("MEMBER");
    }

    @Test
    void generateJoinCode_asMember_returns403() {
        Owned farm = accountOwnedBy("alice");
        String bobToken = join(loginToken(registerUser("bob")), joinCode(farm)).get("token").asString();

        assertThat(post("/api/v1/accounts/" + farm.accountId() + "/join-code", bobToken))
            .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void join_afterFiveInvalidCodes_returns429EvenWithAValidCode() {
        Owned farm = accountOwnedBy("alice");
        String validCode = joinCode(farm);
        String bobToken = loginToken(registerUser("bob"));

        for (int i = 0; i < 5; i++) {
            assertThat(postJson("/api/v1/accounts/join", bobToken, Map.of("joinCode", "WRONGCODE1234")))
                .hasStatus(HttpStatus.FORBIDDEN);
        }

        assertThat(postJson("/api/v1/accounts/join", bobToken, Map.of("joinCode", validCode)))
            .hasStatus(HttpStatus.TOO_MANY_REQUESTS);
    }

    // ---------- switch ----------

    @Test
    void switchAccount_toAnAccountOfTheUser_returnsANewToken() {
        String alice = registerUser("alice");
        String token = loginToken(alice);
        createAccount(token, "Farm");
        JsonNode home = createAccount(token, "Home");

        JsonNode switched = body(post("/api/v1/accounts/" + home.get("publicId").asString() + "/switch", token));

        assertThat(switched.get("publicId").asString()).isEqualTo(home.get("publicId").asString());
        assertThat(switched.get("token").asString()).isNotBlank();
    }

    @Test
    void switchAccount_toAnAccountTheUserDoesNotBelongTo_returns403() {
        Owned farm = accountOwnedBy("alice");
        String bobToken = loginToken(registerUser("bob"));

        assertThat(post("/api/v1/accounts/" + farm.accountId() + "/switch", bobToken)).hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---------- promote, leave, remove ----------

    @Test
    void lastOwner_cannotLeave() {
        Owned farm = accountOwnedBy("alice");

        assertThat(post("/api/v1/accounts/" + farm.accountId() + "/leave", farm.ownerToken()))
            .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void ownerCanLeave_afterPromotingAnotherMember() {
        Owned farm = accountOwnedBy("alice");
        String bob = registerUser("bob");
        join(loginToken(bob), joinCode(farm));

        assertThat(post("/api/v1/accounts/" + farm.accountId() + "/members/" + bob + "/promote", farm.ownerToken()))
            .hasStatus(HttpStatus.NO_CONTENT);
        assertThat(post("/api/v1/accounts/" + farm.accountId() + "/leave", farm.ownerToken()))
            .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(body(get("/api/v1/accounts/mine", loginToken(farm.owner())))).isEmpty();
    }

    @Test
    void twoOwnersLeavingAtTheSameTime_doNotLeaveTheAccountWithoutOwner() throws Exception {
        Owned farm = accountOwnedBy("alice");
        String bob = registerUser("bob");
        String bobToken = join(loginToken(bob), joinCode(farm)).get("token").asString();
        assertThat(post("/api/v1/accounts/" + farm.accountId() + "/members/" + bob + "/promote", farm.ownerToken()))
            .hasStatus(HttpStatus.NO_CONTENT);

        try (Connection aliceLeaving = dataSource.getConnection();
                PreparedStatement lock = aliceLeaving
                    .prepareStatement("SELECT id FROM account WHERE public_id = ? FOR UPDATE");
                PreparedStatement delete = aliceLeaving.prepareStatement("DELETE FROM account_membership "
                        + "WHERE account_id = (SELECT id FROM account WHERE public_id = ?) "
                        + "AND user_id = (SELECT id FROM users WHERE username = ?)")) {
            aliceLeaving.setAutoCommit(false);
            lock.setObject(1, UUID.fromString(farm.accountId()));
            lock.executeQuery();
            delete.setObject(1, UUID.fromString(farm.accountId()));
            delete.setString(2, farm.owner());
            delete.executeUpdate();

            CompletableFuture<MvcTestResult> bobLeaving = CompletableFuture
                .supplyAsync(() -> post("/api/v1/accounts/" + farm.accountId() + "/leave", bobToken));
            await().atMost(Duration.ofSeconds(2))
                .until(() -> bobLeaving.isDone() || jdbcTemplate
                    .queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Integer.class) > 0);
            aliceLeaving.commit();

            assertThat(bobLeaving.get(10, TimeUnit.SECONDS)).hasStatus(HttpStatus.CONFLICT);
        }
    }

    // ---------- revocation ----------

    @Test
    void removedMember_losesAccessImmediately_evenWithAStillValidToken() {
        Owned farm = accountOwnedBy("alice");
        String bob = registerUser("bob");
        String bobToken = join(loginToken(bob), joinCode(farm)).get("token").asString();
        assertThat(get("/api/v1/locations", bobToken)).hasStatusOk();

        assertThat(delete("/api/v1/accounts/" + farm.accountId() + "/members/" + bob, farm.ownerToken()))
            .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(get("/api/v1/locations", bobToken)).hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---------- platform admin ----------

    @Test
    void admin_cannotUseAccountSelfServiceEndpoints() {
        String adminToken = loginToken(createAdmin());

        assertThat(get("/api/v1/accounts/mine", adminToken)).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(postJson("/api/v1/accounts", adminToken, Map.of("name", "Admin account")))
            .hasStatus(HttpStatus.FORBIDDEN);
    }

    // ---------- authentication ----------

    @Test
    void request_withoutToken_returns401() {
        assertThat(get("/api/v1/accounts/mine", null)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void request_withInvalidToken_returns401() {
        assertThat(get("/api/v1/accounts/mine", "not-a-jwt")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

}
