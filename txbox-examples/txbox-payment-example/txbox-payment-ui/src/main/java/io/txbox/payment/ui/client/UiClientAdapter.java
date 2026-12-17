package io.txbox.payment.ui.client;

import com.vaadin.flow.component.notification.Notification;
import java.util.function.Supplier;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@Component
public class UiClientAdapter {

    public <T> T call(String operation, Supplier<T> action) {
        try {
            return action.get();
        } catch (RestClientResponseException exception) {
            throw new PaymentUiClientException(operation + ": " + responseMessage(exception), exception);
        } catch (ResourceAccessException exception) {
            throw new PaymentUiClientException(operation
                    + ": сервис недоступен или не ответил вовремя. Проверьте его состояние и повторите запрос.",
                    exception);
        } catch (RestClientException exception) {
            throw new PaymentUiClientException(operation
                    + ": не удалось выполнить REST-запрос или прочитать ответ сервиса.", exception);
        }
    }

    public void showError(PaymentUiClientException exception) {
        Notification.show(exception.getMessage(), 7000, Notification.Position.BOTTOM_START);
    }

    private String responseMessage(RestClientResponseException exception) {
        var problem = problemDetail(exception);
        if (problem != null && problem.getDetail() != null && !problem.getDetail().isBlank()) {
            return problem.getDetail();
        }
        return switch (exception.getStatusCode().value()) {
            case 400 -> "проверьте корректность введённых данных.";
            case 404 -> "объект не найден. Обновите список.";
            case 409 -> "операция недопустима для текущего статуса. Обновите список.";
            default -> "сервис вернул ошибку HTTP " + exception.getStatusCode().value() + ".";
        };
    }

    private ProblemDetail problemDetail(RestClientResponseException exception) {
        try {
            return exception.getResponseBodyAs(ProblemDetail.class);
        } catch (RestClientException | IllegalStateException exceptionDuringConversion) {
            // Non-ProblemDetail responses use the HTTP-status fallback.
            return null;
        }
    }
}
