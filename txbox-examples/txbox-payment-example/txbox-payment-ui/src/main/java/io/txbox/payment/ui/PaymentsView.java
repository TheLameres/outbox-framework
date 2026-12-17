package io.txbox.payment.ui;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.BigDecimalField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import io.txbox.payment.api.AccountApi;
import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.api.CreatePaymentRequest;
import io.txbox.payment.api.PaymentApi;
import io.txbox.payment.api.PaymentResponse;
import io.txbox.payment.ui.client.PaymentUiClientException;
import io.txbox.payment.ui.client.UiClientAdapter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Route("payments")
@PageTitle("Платежи · TxBox Payment")
public class PaymentsView extends VerticalLayout implements AfterNavigationObserver {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").withZone(ZoneId.systemDefault());

    private final PaymentApi paymentApi;
    private final AccountApi accountApi;
    private final UiClientAdapter client;
    private final Grid<PaymentResponse> paymentsGrid = createPaymentsGrid();

    public PaymentsView(PaymentApi paymentApi, AccountApi accountApi, UiClientAdapter client) {
        this.paymentApi = paymentApi;
        this.accountApi = accountApi;
        this.client = client;

        setPadding(true);
        setWidthFull();
        add(createHeader(), paymentsGrid);
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refresh();
    }

    private HorizontalLayout createHeader() {
        var createButton = new Button("Создать платёж", event -> openCreateDialog());
        createButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        var actions = new HorizontalLayout(new Button("Обновить", event -> refresh()), createButton);
        var header = new HorizontalLayout(new H1("Платежи"), actions);
        header.setWidthFull();
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        return header;
    }

    private void refresh() {
        try {
            paymentsGrid.setItems(client.call("Загрузка платежей", paymentApi::list));
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private Grid<PaymentResponse> createPaymentsGrid() {
        var grid = new Grid<PaymentResponse>();
        grid.addColumn(payment -> payment.id().toString()).setHeader("Id");
        grid.addColumn(PaymentResponse::clientId).setHeader("Клиент");
        grid.addColumn(payment -> payment.amount().toPlainString() + " " + payment.currency()).setHeader("Сумма");
        grid.addColumn(PaymentResponse::status).setHeader("Статус");
        grid.addColumn(payment -> textOrDash(payment.rejectionReason())).setHeader("Причина отказа").setFlexGrow(1);
        grid.addSelectionListener(selection -> selection.getFirstSelectedItem().ifPresent(this::openDetailsDialog));
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private void openDetailsDialog(PaymentResponse payment) {
        paymentsGrid.deselectAll();

        var dialog = new Dialog();
        dialog.setHeaderTitle("Платёж · " + payment.id());
        dialog.setWidth("44em");

        var details = new FormLayout();
        details.setAutoResponsive(true);
        details.setExpandFields(true);
        details.add(readOnlyField("Счёт-источник", payment.sourceAccountId()),
                readOnlyField("Назначение", payment.recipientReference()),
                readOnlyField("Платёж у провайдера", textOrDash(payment.providerPaymentId())),
                readOnlyField("Создан", formatInstant(payment.createdAt())),
                readOnlyField("Обновлён", formatInstant(payment.updatedAt())));
        dialog.add(details, historySection(payment.history()));
        dialog.open();
    }

    private Component historySection(List<PaymentResponse.StatusChange> history) {
        if (history == null || history.isEmpty()) {
            return new VerticalLayout(new H4("История статусов"), new Span("Нет записей о смене статуса."));
        }
        var historyGrid = new Grid<PaymentResponse.StatusChange>();
        historyGrid.addColumn(PaymentsView::statusTransition).setHeader("Переход");
        historyGrid.addColumn(change -> textOrDash(change.reason())).setHeader("Причина");
        historyGrid.addColumn(change -> formatInstant(change.createdAt())).setHeader("Время");
        historyGrid.setItems(history);
        historyGrid.setAllRowsVisible(true);
        historyGrid.setWidthFull();
        return new VerticalLayout(new H4("История статусов"), historyGrid);
    }

    private static String statusTransition(PaymentResponse.StatusChange change) {
        var from = change.fromStatus() == null ? "—" : change.fromStatus().name();
        return from + " → " + change.toStatus();
    }

    private void openCreateDialog() {
        var dialog = new Dialog();
        dialog.setHeaderTitle("Новый платёж");

        var clientId = new TextField("Клиент");
        clientId.setMaxLength(64);
        var sourceAccount = new ComboBox<AccountResponse>("Счёт-источник");
        try {
            sourceAccount.setItems(client.call("Загрузка счетов", accountApi::list));
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
        sourceAccount.setItemLabelGenerator(this::accountLabel);
        var amount = new BigDecimalField("Сумма");
        var currency = new TextField("Валюта");
        currency.setValue("RUB");
        currency.setReadOnly(true);
        var recipientReference = new TextField("Назначение");
        recipientReference.setMaxLength(255);

        var form = new FormLayout(clientId, sourceAccount, amount, currency, recipientReference);
        form.setAutoResponsive(true);
        form.setExpandFields(true);
        form.setMinWidth("28em");

        var binder = new Binder<PaymentForm>();
        binder.forField(clientId).asRequired("Укажите клиента.")
                .bind(PaymentForm::getClientId, PaymentForm::setClientId);
        binder.forField(sourceAccount).asRequired("Выберите счёт-источник.")
                .bind(PaymentForm::getSourceAccount, PaymentForm::setSourceAccount);
        binder.forField(amount).asRequired("Укажите сумму.")
                .withValidator(value -> value != null && value.signum() > 0, "Сумма должна быть больше нуля.")
                .bind(PaymentForm::getAmount, PaymentForm::setAmount);
        binder.forField(recipientReference).asRequired("Укажите назначение.")
                .bind(PaymentForm::getRecipientReference, PaymentForm::setRecipientReference);

        var cancel = new Button("Вернуться", event -> dialog.close());
        var submit = new Button("Создать", event -> submitPayment(dialog, binder));
        submit.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(cancel, submit);
        dialog.add(form);
        dialog.open();
    }

    private void submitPayment(Dialog dialog, Binder<PaymentForm> binder) {
        var form = new PaymentForm();
        if (!binder.writeBeanIfValid(form)) {
            return;
        }
        try {
            client.call("Создание платежа", () -> paymentApi.create(
                    UUID.randomUUID().toString(),
                    new CreatePaymentRequest(form.getClientId().trim(), form.getSourceAccount().accountId(),
                            form.getAmount(), "RUB", form.getRecipientReference().trim())));
            dialog.close();
            Notification.show("Платёж создан.");
            refresh();
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private String accountLabel(AccountResponse account) {
        return account.accountId() + " · " + account.accountType()
                + " · доступно " + account.availableBalance() + " " + account.currency();
    }

    private static TextField readOnlyField(String label, String value) {
        var field = new TextField(label);
        field.setValue(textOrDash(value));
        field.setReadOnly(true);
        return field;
    }

    private static String textOrDash(Object value) {
        return value == null || value.toString().isBlank() ? "—" : value.toString();
    }

    private static String formatInstant(Instant instant) {
        return instant == null ? "—" : TIME_FORMAT.format(instant);
    }

    // Binder требует мутабельный bean — record с сеттерами несовместим.
    private static class PaymentForm {

        private String clientId;
        private AccountResponse sourceAccount;
        private BigDecimal amount;
        private String recipientReference;

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public AccountResponse getSourceAccount() {
            return sourceAccount;
        }

        public void setSourceAccount(AccountResponse sourceAccount) {
            this.sourceAccount = sourceAccount;
        }

        public BigDecimal getAmount() {
            return amount;
        }

        public void setAmount(BigDecimal amount) {
            this.amount = amount;
        }

        public String getRecipientReference() {
            return recipientReference;
        }

        public void setRecipientReference(String recipientReference) {
            this.recipientReference = recipientReference;
        }
    }
}
