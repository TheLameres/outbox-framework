package io.txbox.payment.ui.client;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.ResolvableType;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.http.client.MockClientHttpResponse;
import org.springframework.web.client.HttpMessageConverterExtractor;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

class UiClientAdapterTest {

    private final UiClientAdapter adapter = new UiClientAdapter();

    @Test
    void problemDetailBodyIsShownAsDetail() {
        var exception = responseException(HttpStatus.CONFLICT, MediaType.APPLICATION_PROBLEM_JSON, """
                {"type":"about:blank","title":"Conflict","status":409,
                 "detail":"Платёж с таким Idempotency-Key уже был обработан"}
                """);

        assertThatThrownBy(() -> adapter.call("создание платежа", () -> { throw exception; }))
                .isInstanceOf(PaymentUiClientException.class)
                .hasMessageContaining("Платёж с таким Idempotency-Key уже был обработан");
    }

    @Test
    void bodyWithoutProblemDetailFallsBackToStatusText() {
        var exception = responseException(HttpStatus.INTERNAL_SERVER_ERROR, MediaType.TEXT_PLAIN, "boom");

        assertThatThrownBy(() -> adapter.call("создание платежа", () -> { throw exception; }))
                .isInstanceOf(PaymentUiClientException.class)
                .hasMessageContaining("сервис вернул ошибку HTTP 500");
    }

    @Test
    void networkFailureYieldsUnavailableMessage() {
        var exception = new ResourceAccessException("Connection refused");

        assertThatThrownBy(() -> adapter.call("создание платежа", () -> { throw exception; }))
                .isInstanceOf(PaymentUiClientException.class)
                .hasMessageContaining("сервис недоступен");
    }

    /**
     * Миникопия StatusHandler.initBodyConvertFunction: RestClient привязывает к
     * исключению функцию декодирования тела настоящими конвертерами — без неё
     * getResponseBodyAs() бросает IllegalStateException.
     */
    private static RestClientResponseException responseException(HttpStatus status, MediaType contentType,
            String body) {
        var content = body.getBytes(StandardCharsets.UTF_8);
        var converters = new RestTemplate().getMessageConverters();
        var response = new MockClientHttpResponse(content, status);
        response.getHeaders().setContentType(contentType);
        var exception = new RestClientResponseException(status.toString(), status, status.name(),
                response.getHeaders(), content, StandardCharsets.UTF_8);
        exception.setBodyConvertFunction(resolvableType -> decode(response, resolvableType, converters));
        return exception;
    }

    private static Object decode(MockClientHttpResponse response, ResolvableType targetType,
            List<HttpMessageConverter<?>> converters) {
        try {
            return new HttpMessageConverterExtractor<>(targetType.getType(), converters).extractData(response);
        } catch (IOException ex) {
            throw new RestClientException("Не удалось декодировать тело ответа " + targetType, ex);
        }
    }
}
