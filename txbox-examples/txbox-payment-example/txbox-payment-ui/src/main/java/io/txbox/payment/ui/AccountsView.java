package io.txbox.payment.ui;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.textfield.NumberField;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.binder.Binder;
import com.vaadin.flow.data.binder.ValidationException;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import io.txbox.payment.api.AccountApi;
import io.txbox.payment.api.AccountResponse;
import io.txbox.payment.api.AccountType;
import io.txbox.payment.api.CreateAccountRequest;
import io.txbox.payment.ui.client.PaymentUiClientException;
import io.txbox.payment.ui.client.UiClientAdapter;
import java.math.BigDecimal;

@Route("accounts")
@PageTitle("Счета · TxBox Payment")
public class AccountsView extends VerticalLayout implements AfterNavigationObserver {

    private static final String CURRENCY = "RUB";

    private final AccountApi accounts;
    private final UiClientAdapter client;
    private final Grid<AccountResponse> grid = createGrid();
    private final Binder<CreateAccountRequest> binder = new Binder<>(CreateAccountRequest.class);
    private final TextField accountIdField = new TextField("Идентификатор счёта");
    private final Select<AccountType> typeSelect = new Select<>();
    private final TextField currencyField = new TextField("Валюта");
    private final NumberField postedBalanceField = new NumberField("Начальный остаток");

    public AccountsView(AccountApi accounts, UiClientAdapter client) {
        this.accounts = accounts;
        this.client = client;

        setPadding(true);
        setWidthFull();
        add(createHeader(), grid, new H2("Открыть счёт"), createForm());
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refresh();
    }

    private HorizontalLayout createHeader() {
        var refreshButton = new Button("Обновить", event -> refresh());
        var header = new HorizontalLayout(new H1("Счета"), refreshButton);
        header.setWidthFull();
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        return header;
    }

    private void refresh() {
        try {
            grid.setItems(client.call("Загрузка счетов", accounts::list));
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private FormLayout createForm() {
        accountIdField.setMaxLength(64);
        typeSelect.setLabel("Тип счёта");
        typeSelect.setItems(AccountType.values());
        currencyField.setReadOnly(true);
        postedBalanceField.setMin(0.0);
        postedBalanceField.setStep(0.01);

        binder.forField(accountIdField)
                .asRequired("Укажите идентификатор счёта.")
                .withValidator(value -> value != null && !value.isBlank(), "Идентификатор не может состоять из одних пробелов.")
                .bind("accountId");
        binder.forField(typeSelect)
                .asRequired("Выберите тип счёта.")
                .bind("accountType");
        binder.forField(postedBalanceField)
                .asRequired("Укажите начальный остаток.")
                .withConverter(value -> value == null ? null : BigDecimal.valueOf(value),
                        value -> value == null ? null : value.doubleValue())
                .withValidator(value -> value == null || value.signum() >= 0, "Остаток не может быть отрицательным.")
                .withValidator(value -> value == null || value.scale() <= 2, "Максимум 2 знака после точки.")
                .bind("postedBalance");
        binder.bind(currencyField, "currency");
        resetForm();

        var save = new Button("Создать счёт", event -> createAccount());
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        var form = new FormLayout();
        form.setAutoResponsive(true);
        form.setExpandColumns(true);
        form.setExpandFields(true);
        form.setMinWidth("24em");
        form.addFormRow(accountIdField, typeSelect);
        form.addFormRow(currencyField, postedBalanceField);
        form.add(save);
        return form;
    }

    private void createAccount() {
        CreateAccountRequest request;
        try {
            request = binder.writeRecord();
        } catch (ValidationException exception) {
            // Binder уже пометил поля ошибками валидации.
            return;
        }
        try {
            client.call("Открытие счёта", () -> accounts.create(request));
            Notification.show("Счёт создан.");
            resetForm();
            refresh();
        } catch (PaymentUiClientException exception) {
            client.showError(exception);
        }
    }

    private void resetForm() {
        binder.readRecord(new CreateAccountRequest(null, null, CURRENCY, BigDecimal.ZERO));
    }

    private Grid<AccountResponse> createGrid() {
        var grid = new Grid<AccountResponse>();
        grid.addColumn(AccountResponse::accountId).setHeader("Счёт");
        grid.addColumn(AccountResponse::accountType).setHeader("Тип");
        grid.addColumn(AccountResponse::currency).setHeader("Валюта");
        grid.addColumn(AccountResponse::postedBalance).setHeader("Posted");
        grid.addColumn(AccountResponse::reservedBalance).setHeader("Reserved");
        grid.addColumn(AccountResponse::availableBalance).setHeader("Available");
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }
}
