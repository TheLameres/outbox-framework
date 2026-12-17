package io.txbox.payment.ui;

import com.somecompany.payment.contract.ProviderPaymentApi;
import com.somecompany.payment.contract.ProviderPaymentResponse;
import com.somecompany.payment.contract.ProviderStatementResponse;
import com.somecompany.payment.contract.RejectPaymentRequest;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.binder.ValidationException;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import io.txbox.payment.ui.client.PaymentUiClientException;
import io.txbox.payment.ui.client.UiClientAdapter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Route("provider")
@PageTitle("Провайдер · TxBox Payment")
public class ProviderView extends VerticalLayout implements AfterNavigationObserver {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").withZone(ZoneId.systemDefault());

    private final ProviderPaymentApi providerApi;
    private final UiClientAdapter client;
    private final Grid<ProviderPaymentResponse> operationsGrid = createOperationsGrid();
    private final Grid<ProviderStatementResponse.Line> statementGrid = createStatementGrid();
    private final Span statementInfo = new Span("Выписка не загружена.");

    public ProviderView(ProviderPaymentApi providerApi, UiClientAdapter client) {
        this.providerApi = providerApi;
        this.client = client;

        setPadding(true);
        setWidthFull();
        add(createHeader(), operationsGrid, statementPanel());
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refresh();
    }

    private HorizontalLayout createHeader() {
        var header = new HorizontalLayout(new H1("Провайдер"), new Button("Обновить", event -> refresh()));
        header.setWidthFull();
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        return header;
    }

    private void refresh() {
        try {
            operationsGrid.setItems(client.call("Загрузка операций провайдера", providerApi::listPayments));
            var statement = client.call("Загрузка выписки", providerApi::currentStatement);
            statementInfo.setText("Выписка " + textOrDash(statement.statementId())
                    + " · сгенерирована " + formatInstant(statement.generatedAt()));
            statementGrid.setItems(statement.lines() == null ? List.<ProviderStatementResponse.Line>of() : statement.lines());
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private Grid<ProviderPaymentResponse> createOperationsGrid() {
        var grid = new Grid<ProviderPaymentResponse>();
        grid.addColumn(ProviderPaymentResponse::paymentId).setHeader("Payment");
        grid.addColumn(ProviderPaymentResponse::providerPaymentId).setHeader("Операция");
        grid.addColumn(payment -> payment.amount().toPlainString() + " " + payment.currency()).setHeader("Сумма");
        grid.addColumn(ProviderPaymentResponse::status).setHeader("Статус");
        grid.addColumn(payment -> textOrDash(payment.rejectionReason())).setHeader("Причина отказа").setFlexGrow(1);
        grid.addColumn(payment -> formatInstant(payment.acceptedAt())).setHeader("Принята");
        grid.addColumn(payment -> formatInstant(payment.processedAt())).setHeader("Обработана");
        grid.addComponentColumn(this::actionButtons).setHeader("Действия");
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private HorizontalLayout actionButtons(ProviderPaymentResponse payment) {
        // shortcut: succeed без диалога подтверждения — повтор по SUCCEEDED для провайдера безвреден (no-op); добавить подтверждение, когда провайдер получит разрушительные операции.
        var succeed = new Button("Успех", event -> succeed(payment));
        var reject = new Button("Отказ", event -> openRejectDialog(payment));
        return new HorizontalLayout(succeed, reject);
    }

    private void succeed(ProviderPaymentResponse payment) {
        try {
            client.call("Завершение операции", () -> providerApi.succeed(payment.paymentId()));
            Notification.show("Операция завершена успехом.");
            refresh();
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private void openRejectDialog(ProviderPaymentResponse payment) {
        var dialog = new Dialog();
        dialog.setHeaderTitle("Отказ платежа · " + payment.paymentId());

        var reason = new TextArea("Причина");
        reason.setMaxLength(500);

        var form = new FormLayout(reason);
        form.setAutoResponsive(true);
        form.setExpandFields(true);
        form.setMinWidth("28em");

        var binder = new Binder<RejectPaymentRequest>(RejectPaymentRequest.class);
        binder.forField(reason)
                .asRequired("Укажите причину отказа.")
                .withValidator(value -> value == null || !value.isBlank(), "Причина не может состоять из одних пробелов.")
                .withValidator(value -> value == null || value.length() <= 500, "Максимум 500 символов.")
                .bind("reason");

        var cancel = new Button("Вернуться", event -> dialog.close());
        var submit = new Button("Отказать", event -> submitReject(dialog, binder, payment.paymentId()));
        submit.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(cancel, submit);
        dialog.add(form);
        dialog.open();
    }

    private void submitReject(Dialog dialog, Binder<RejectPaymentRequest> binder, UUID paymentId) {
        RejectPaymentRequest request;
        try {
            request = binder.writeRecord();
        } catch (ValidationException exception) {
            // Binder уже пометил поля ошибками валидации.
            return;
        }
        try {
            client.call("Отказ платежа", () -> providerApi.reject(paymentId, request));
            dialog.close();
            Notification.show("Платёж отклонён.");
            refresh();
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private Component statementPanel() {
        var panel = new VerticalLayout(new H2("Выписка"), statementInfo, statementGrid);
        panel.setPadding(false);
        panel.setSpacing(false);
        return panel;
    }

    private Grid<ProviderStatementResponse.Line> createStatementGrid() {
        var grid = new Grid<ProviderStatementResponse.Line>();
        grid.addColumn(ProviderStatementResponse.Line::paymentId).setHeader("Payment");
        grid.addColumn(ProviderStatementResponse.Line::providerPaymentId).setHeader("Операция");
        grid.addColumn(line -> line.amount().toPlainString() + " " + line.currency()).setHeader("Сумма");
        grid.addColumn(ProviderStatementResponse.Line::status).setHeader("Статус");
        grid.addColumn(line -> formatInstant(line.processedAt())).setHeader("Обработана");
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private static String textOrDash(Object value) {
        return value == null || value.toString().isBlank() ? "—" : value.toString();
    }

    private static String formatInstant(Instant instant) {
        return instant == null ? "—" : TIME_FORMAT.format(instant);
    }
}
