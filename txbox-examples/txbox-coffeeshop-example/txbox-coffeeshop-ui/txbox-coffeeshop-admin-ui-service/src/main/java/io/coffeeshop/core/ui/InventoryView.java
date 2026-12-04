package io.coffeeshop.core.ui;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.NumberField;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import io.coffeeshop.core.ui.client.InventoryHttpService;
import io.coffeeshop.core.ui.client.UiClientAdapter;
import io.coffeeshop.core.ui.client.UiClientException;
import io.coffeeshop.core.ui.client.dto.AmountRequest;
import io.coffeeshop.core.ui.client.dto.ReservationResponse;
import io.coffeeshop.core.ui.client.dto.StockCorrectionRequest;
import io.coffeeshop.core.ui.client.dto.StockResponse;
import java.math.BigDecimal;

@Route("inventory")
@PageTitle("Склад · TxBox Coffee")
@Menu(title = "Склад", order = 3)
public class InventoryView extends VerticalLayout implements AfterNavigationObserver {

    private final InventoryHttpService inventoryService;
    private final UiClientAdapter client;
    private final Grid<StockResponse> stockGrid = createStockGrid();
    private final Grid<ReservationResponse> reservationsGrid = createReservationsGrid();

    public InventoryView(InventoryHttpService inventoryService, UiClientAdapter client) {
        this.inventoryService = inventoryService;
        this.client = client;

        setPadding(true);
        setWidthFull();
        add(createHeader(), new H2("Остатки"), stockGrid,
                new H2("Резервы по заказам"), reservationsGrid);
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refresh();
    }

    private HorizontalLayout createHeader() {
        var refreshButton = new Button("Обновить", event -> refresh());
        var header = new HorizontalLayout(new H1("Склад"), refreshButton);
        header.setWidthFull();
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        return header;
    }

    private void refresh() {
        refreshStock();
        refreshReservations();
    }

    private void refreshStock() {
        try {
            stockGrid.setItems(client.call("Загрузка остатков", inventoryService::stock));
        } catch (UiClientException exception) {
            client.showError(exception);
        }
    }

    private void refreshReservations() {
        try {
            reservationsGrid.setItems(client.call("Загрузка резервов", inventoryService::reservations));
        } catch (UiClientException exception) {
            client.showError(exception);
        }
    }

    private Grid<StockResponse> createStockGrid() {
        var grid = new Grid<StockResponse>();
        grid.addColumn(StockResponse::ingredientCode).setHeader("Ингредиент");
        grid.addColumn(StockResponse::unit).setHeader("Единица");
        grid.addColumn(StockResponse::onHand).setHeader("onHand");
        grid.addColumn(StockResponse::reserved).setHeader("Зарезервировано");
        grid.addColumn(StockResponse::available).setHeader("Доступно");
        grid.addComponentColumn(stock -> {
            var replenish = new Button("Пополнить", event -> openReplenishDialog(stock));
            replenish.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            var correct = new Button("Скорректировать onHand", event -> openCorrectionDialog(stock));
            return new HorizontalLayout(replenish, correct);
        }).setHeader("Действия").setFlexGrow(1);
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private Grid<ReservationResponse> createReservationsGrid() {
        var grid = new Grid<ReservationResponse>();
        grid.addColumn(reservation -> reservation.orderId().toString()).setHeader("Заказ");
        grid.addColumn(ReservationResponse::ingredientCode).setHeader("Ингредиент");
        grid.addColumn(ReservationResponse::amount).setHeader("Количество");
        grid.addColumn(ReservationResponse::unit).setHeader("Единица");
        grid.addColumn(ReservationResponse::status).setHeader("Статус");
        grid.addColumn(ReservationResponse::createdAt).setHeader("Создан");
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private void openReplenishDialog(StockResponse stock) {
        var dialog = new Dialog();
        dialog.setHeaderTitle("Пополнение · " + stock.ingredientCode());
        var amount = new NumberField("Количество, " + stock.unit());
        amount.setMin(0.01);
        amount.setStep(0.01);
        amount.setValue(1.0);
        amount.setRequiredIndicatorVisible(true);
        amount.setWidthFull();
        dialog.add(numberFieldForm(amount));

        var cancel = new Button("Вернуться", event -> dialog.close());
        var confirm = new Button("Пополнить", event -> {
            var value = amount.getValue();
            if (value == null || value <= 0) {
                showInvalidField(amount, "Количество должно быть больше нуля.");
                return;
            }
            try {
                client.call("Пополнение остатка", () -> inventoryService.replenish(
                        stock.ingredientCode(), new AmountRequest(BigDecimal.valueOf(value))));
                dialog.close();
                Notification.show("Остаток пополнен.");
                refreshStock();
            } catch (UiClientException exception) {
                client.showError(exception);
            }
        });
        confirm.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(cancel, confirm);
        dialog.open();
    }

    private void openCorrectionDialog(StockResponse stock) {
        var dialog = new Dialog();
        dialog.setHeaderTitle("Коррекция onHand · " + stock.ingredientCode());
        var onHand = new NumberField("Новый onHand, " + stock.unit());
        onHand.setMin(0);
        onHand.setStep(0.01);
        onHand.setValue(stock.onHand().doubleValue());
        onHand.setHelperText("Не ниже зарезервированного количества: " + stock.reserved());
        onHand.setRequiredIndicatorVisible(true);
        onHand.setWidthFull();
        dialog.add(numberFieldForm(onHand));

        var cancel = new Button("Вернуться", event -> dialog.close());
        var confirm = new Button("Сохранить onHand", event -> {
            var value = onHand.getValue();
            if (value == null || value < 0) {
                showInvalidField(onHand, "Остаток не может быть отрицательным.");
                return;
            }
            var corrected = BigDecimal.valueOf(value);
            if (corrected.compareTo(stock.reserved()) < 0) {
                showInvalidField(onHand, "Остаток не может быть ниже зарезервированного количества.");
                return;
            }
            try {
                client.call("Коррекция остатка", () -> inventoryService.correct(
                        stock.ingredientCode(), new StockCorrectionRequest(corrected)));
                dialog.close();
                Notification.show("Остаток скорректирован.");
                refreshStock();
            } catch (UiClientException exception) {
                client.showError(exception);
            }
        });
        confirm.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(cancel, confirm);
        dialog.open();
    }

    private static FormLayout numberFieldForm(NumberField field) {
        field.setInvalid(false);
        field.setErrorMessage(null);
        field.addValueChangeListener(event -> {
            field.setInvalid(false);
            field.setErrorMessage(null);
        });
        var form = new FormLayout(field);
        form.setAutoResponsive(true);
        form.setExpandFields(true);
        form.setMinWidth("24em");
        return form;
    }

    private static void showInvalidField(NumberField field, String message) {
        field.setInvalid(true);
        field.setErrorMessage(message);
        Notification.show(message);
    }
}
