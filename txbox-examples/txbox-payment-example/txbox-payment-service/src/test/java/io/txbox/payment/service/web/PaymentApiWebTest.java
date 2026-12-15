package io.txbox.payment.service.web;

import io.txbox.payment.service.service.ConflictException;
import io.txbox.payment.service.service.PaymentService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.NoSuchElementException;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = PaymentController.class)
class PaymentApiWebTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    PaymentService paymentService;

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "-10.00", "100.999"})
    @DisplayName("400 ProblemDetail для нулевой, отрицательной суммы или масштаба > 2")
    void invalidAmount_returns400(String amount) throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientId":"demo-client","sourceAccountId":"acc-client-1",
                                 "amount":"%s","currency":"RUB","recipientReference":"INV-1"}
                                """.formatted(amount)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("400 ProblemDetail для неподдерживаемой валюты")
    void nonRubCurrency_returns400() throws Exception {
        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientId":"demo-client","sourceAccountId":"acc-client-1",
                                 "amount":"10.00","currency":"USD","recipientReference":"INV-1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    @DisplayName("404 ProblemDetail для неизвестного платежа")
    void unknownPayment_returns404() throws Exception {
        var id = UUID.randomUUID();
        when(paymentService.get(id)).thenThrow(new NoSuchElementException("Payment not found: " + id));

        mockMvc.perform(get("/api/payments/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("409 ProblemDetail при повторном Idempotency-Key с другим запросом")
    void idempotencyConflict_returns409() throws Exception {
        when(paymentService.create(eq("key-1"), any()))
                .thenThrow(new ConflictException("Idempotency-Key 'key-1' was already used with a different request"));

        mockMvc.perform(post("/api/payments")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"clientId":"demo-client","sourceAccountId":"acc-client-1",
                                 "amount":"100.00","currency":"RUB","recipientReference":"INV-2"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409));
    }
}
