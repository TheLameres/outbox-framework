package io.coffeeshop.core.ui;

import com.vaadin.flow.component.Component;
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
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import io.coffeeshop.core.ui.client.OrderHttpService;
import io.coffeeshop.core.ui.client.UiClientAdapter;
import io.coffeeshop.core.ui.client.UiClientException;
import io.coffeeshop.core.ui.client.dto.MenuItemResponse;
import io.coffeeshop.core.ui.client.dto.MoneyDto;
import io.coffeeshop.core.ui.client.dto.OrderResponse;
import io.coffeeshop.core.ui.client.dto.PlaceOrderRequest;
import io.coffeeshop.core.ui.client.dto.ReasonRequest;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Route("/")
@PageTitle("Клиент · TxBox Coffee")
@Menu(title = "Клиент", order = 1)
public class RootView extends VerticalLayout implements AfterNavigationObserver {

    private static final Set<String> CANCELLABLE_STATUSES = Set.of("PLACED", "CONFIRMED", "PREPARING");

    private final OrderHttpService orderService;
    private final UiClientAdapter client;
    private final FormLayout menuForm = new FormLayout();
    private final Button placeOrderButton = new Button("Оформить заказ", event -> placeOrder());
    private final Grid<OrderResponse> ordersGrid = createOrdersGrid();
    private List<MenuSelection> menuSelections = List.of();

    public RootView(OrderHttpService orderService, UiClientAdapter client) {
        this.orderService = orderService;
        this.client = client;

        setPadding(true);
        setWidthFull();
        menuForm.setAutoResponsive(true);
        menuForm.setExpandColumns(true);
        menuForm.setExpandFields(true);
        menuForm.setMaxWidth("70em");
        placeOrderButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        placeOrderButton.setEnabled(false);

        add(createHeader(), new H2("Меню"), menuForm, placeOrderButton,
                new H2("Заказы"), ordersGrid);
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refresh();
    }

    private HorizontalLayout createHeader() {
        var refreshButton = new Button("Обновить", event -> refresh());
        var header = new HorizontalLayout(new H1("Клиент"), refreshButton);
        header.setWidthFull();
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        return header;
    }

    private void refresh() {
        refreshMenu();
        refreshOrders();
    }

    private void refreshMenu() {
        try {
            var menu = client.call("Загрузка меню", orderService::menu);
            menuSelections = menu.stream().map(this::createMenuSelection).toList();
            menuForm.removeAll();
            menuForm.add(menuSelections.stream()
                    .map(MenuSelection::quantity)
                    .toArray(Component[]::new));
            placeOrderButton.setEnabled(!menuSelections.isEmpty());
        } catch (UiClientException exception) {
            client.showError(exception);
        }
    }

    private void refreshOrders() {
        try {
            ordersGrid.setItems(client.call("Загрузка заказов", orderService::orders));
        } catch (UiClientException exception) {
            client.showError(exception);
        }
    }

    private MenuSelection createMenuSelection(MenuItemResponse item) {
        var quantity = new IntegerField(item.name());
        var description = item.description() == null || item.description().isBlank()
                ? formatMoney(item.price())
                : item.description() + " · " + formatMoney(item.price());
        quantity.setHelperText(description);
        quantity.setMin(0);
        quantity.setStep(1);
        quantity.setValue(0);
        quantity.setWidthFull();
        return new MenuSelection(item.code(), quantity);
    }

    private void placeOrder() {
        var lines = menuSelections.stream()
                .filter(selection -> selection.quantity().getValue() != null
                        && selection.quantity().getValue() > 0)
                .map(selection -> new PlaceOrderRequest.Line(
                        selection.menuItemCode(), selection.quantity().getValue()))
                .toList();
        if (lines.isEmpty()) {
            Notification.show("Выберите хотя бы одну позицию и укажите количество больше нуля.");
            return;
        }
        try {
            var order = client.call("Оформление заказа",
                    () -> orderService.place(new PlaceOrderRequest(lines)));
            // Reset only the local input fields after the order was accepted.
            menuSelections.forEach(selection -> selection.quantity().setValue(0));
            Notification.show("Заказ " + order.id() + " оформлен.", 4000,
                    Notification.Position.BOTTOM_START);
            refreshOrders();
        } catch (UiClientException exception) {
            client.showError(exception);
        }
    }

    private Grid<OrderResponse> createOrdersGrid() {
        var grid = new Grid<OrderResponse>();
        grid.addColumn(order -> order.id().toString()).setHeader("Заказ");
        grid.addColumn(this::formatLines).setHeader("Состав").setFlexGrow(2);
        grid.addColumn(order -> formatMoney(order.total())).setHeader("Сумма");
        grid.addColumn(OrderResponse::status).setHeader("Статус");
        grid.addColumn(order -> textOrDash(order.cancellationReason())).setHeader("Код причины");
        grid.addColumn(order -> textOrDash(order.failureReason())).setHeader("Причина").setFlexGrow(1);
        grid.addColumn(OrderResponse::placedAt).setHeader("Оформлен");
        grid.addComponentColumn(order -> {
            var cancel = new Button("Отменить", event -> openCancelDialog(order));
            cancel.setEnabled(CANCELLABLE_STATUSES.contains(order.status()));
            return cancel;
        }).setHeader("Действие");
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private void openCancelDialog(OrderResponse order) {
        var dialog = new Dialog();
        dialog.setHeaderTitle("Отмена заказа " + order.id());
        var reason = new TextArea("Причина отмены");
        reason.setRequiredIndicatorVisible(true);
        reason.setMaxLength(500);
        reason.setWidthFull();
        reason.addValueChangeListener(event -> {
            reason.setInvalid(false);
            reason.setErrorMessage(null);
        });
        var form = new FormLayout(reason);
        form.setAutoResponsive(true);
        form.setExpandFields(true);
        form.setMinWidth("24em");
        dialog.add(form);

        var cancel = new Button("Вернуться", event -> dialog.close());
        var confirm = new Button("Отменить заказ", event -> {
            if (reason.getValue() == null || reason.getValue().isBlank()) {
                reason.setInvalid(true);
                reason.setErrorMessage("Укажите причину отмены.");
                return;
            }
            try {
                client.call("Отмена заказа", () -> orderService.cancel(
                        order.id(), new ReasonRequest(reason.getValue().trim())));
                dialog.close();
                Notification.show("Заказ отменён.");
                refreshOrders();
            } catch (UiClientException exception) {
                client.showError(exception);
            }
        });
        confirm.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(cancel, confirm);
        dialog.open();
    }

    private String formatLines(OrderResponse order) {
        return order.lines().stream()
                .map(line -> line.name() + " × " + line.quantity())
                .collect(Collectors.joining(", "));
    }

    private static String formatMoney(MoneyDto money) {
        return money.amount() + " " + money.currency();
    }

    private static String textOrDash(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private record MenuSelection(String menuItemCode, IntegerField quantity) {
    }
}
