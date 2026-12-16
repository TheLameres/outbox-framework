package io.txbox.payment.service.web;

import io.txbox.payment.service.PaymentServiceApplication;
import io.txbox.payment.service.TestContainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.somecompany.payment.contract.ProviderPaymentApi;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Интеграционные проверки REST-создания счетов на реальном PostgreSQL 17:
 * 201/409/400-контракты, конкурентное создание и генерация api-docs springdoc.
 */
@SpringBootTest(classes = PaymentServiceApplication.class)
@Import(TestContainersConfiguration.class)
@AutoConfigureMockMvc
class AccountApiIntegrationTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    WebApplicationContext context;
    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    ProviderPaymentApi providerApi;

    @BeforeEach
    void cleanupTestAccounts() {
        jdbcTemplate.update("DELETE FROM account WHERE id IN ('acc-new-1', 'acc-race', 'acc-dup')");
    }

    @Test
    @DisplayName("201: счёт создаётся с нулевым резервом и виден в GET")
    void create_returns201WithZeroReserve() throws Exception {
        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"accountId":"acc-new-1","accountType":"CUSTOMER",
                                 "currency":"RUB","postedBalance":"250.00"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountId").value("acc-new-1"))
                .andExpect(jsonPath("$.accountType").value("CUSTOMER"))
                .andExpect(jsonPath("$.postedBalance").value(250.00))
                .andExpect(jsonPath("$.reservedBalance").value(0.00))
                .andExpect(jsonPath("$.availableBalance").value(250.00));

        mockMvc.perform(get("/api/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.accountId == 'acc-new-1')]").exists());
    }

    @Test
    @DisplayName("409: повтор accountId не меняет существующий счёт")
    void duplicate_returns409WithoutChanges() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO account (id, account_type, currency, posted_balance, reserved_balance, created_at, updated_at)
                VALUES ('acc-dup', 'CUSTOMER', 'RUB', 500.00, 100.00, now(), now())
                """);

        mockMvc.perform(post("/api/accounts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"accountId":"acc-dup","accountType":"CUSTOMER",
                                 "currency":"RUB","postedBalance":"1.00"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409));

        var row = jdbcTemplate.queryForObject(
                "SELECT posted_balance, reserved_balance FROM account WHERE id = 'acc-dup'",
                (rs, i) -> new double[] {rs.getBigDecimal(1).doubleValue(), rs.getBigDecimal(2).doubleValue()});
        assertThat(row).containsExactly(500.00, 100.00);
    }

    @Test
    @DisplayName("400: пустой accountId, не-RUB валюта, отрицательный баланс")
    void invalidInput_returns400() throws Exception {
        record Case(String accountId, String accountType, String currency, String postedBalance, String field) {
        }
        var cases = List.of(
                new Case("", "CUSTOMER", "RUB", "10.00", "accountId"),
                new Case("x".repeat(65), "CUSTOMER", "RUB", "10.00", "accountId"),
                // Невалидный enum отсекает Jackson (400 от HttpMessageNotReadableException):
                // в detail имя enum-типа AccountType, а не имя поля
                new Case("acc-bad-type", "PROVIDER_CLEARING", "RUB", "10.00", "AccountType"),
                new Case("acc-usd", "CUSTOMER", "USD", "10.00", "currency"),
                new Case("acc-neg", "CUSTOMER", "RUB", "-1.00", "postedBalance"));

        for (var c : cases) {
            mockMvc.perform(post("/api/accounts")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"accountId":"%s","accountType":"%s","currency":"%s","postedBalance":"%s"}
                                    """.formatted(c.accountId(), c.accountType(), c.currency(), c.postedBalance())))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value(containsString(c.field())));
        }
    }

    @Test
    @DisplayName("Конкурентное создание одного accountId: ровно один 201, второй 409")
    void concurrentCreate_singleWinner() throws Exception {
        var request = """
                {"accountId":"acc-race","accountType":"CUSTOMER","currency":"RUB","postedBalance":"50.00"}
                """;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            // Отдельный MockMvc на поток: общий экземпляр не рассчитан на параллельный perform
            // (редкий 201/201 был гонкой чтения ответа в тестовой инфраструктуре, не в приложении).
            var barrier = new CyclicBarrier(2);
            Callable<Integer> call = () -> {
                var threadMockMvc = MockMvcBuilders.webAppContextSetup(context).build();
                barrier.await(5, TimeUnit.SECONDS);
                return threadMockMvc.perform(post("/api/accounts")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            };
            var results = executor.invokeAll(List.of(call, call)).stream()
                    .map(f -> {
                        try {
                            return f.get();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .toList();

            assertThat(results).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM account WHERE id = 'acc-race'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("springdoc: /v3/api-docs содержит эндпоинты трёх API с описаниями из интерфейсов")
    void apiDocs_containsContractedEndpoints() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/payments'].post.tags[0]").value("Payments"))
                .andExpect(jsonPath("$.paths['/api/payments'].post.summary").isNotEmpty())
                .andExpect(jsonPath("$.paths['/api/accounts'].get.tags[0]").value("Accounts"))
                .andExpect(jsonPath("$.paths['/api/accounts'].post.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/reconciliations/run'].post.tags[0]").value("Reconciliations"))
                .andExpect(jsonPath("$.paths['/api/reconciliations/{id}'].get.tags[0]").value("Reconciliations"));
    }
}
