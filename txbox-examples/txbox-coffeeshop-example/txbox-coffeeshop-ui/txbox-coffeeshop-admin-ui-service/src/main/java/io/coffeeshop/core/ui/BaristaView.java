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
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.router.AfterNavigationEvent;
import com.vaadin.flow.router.AfterNavigationObserver;
import com.vaadin.flow.router.Menu;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import io.coffeeshop.core.ui.client.BaristaHttpService;
import io.coffeeshop.core.ui.client.UiClientAdapter;
import io.coffeeshop.core.ui.client.UiClientException;
import io.coffeeshop.core.ui.client.dto.ReasonRequest;
import io.coffeeshop.core.ui.client.dto.TicketResponse;
import java.util.function.Supplier;

@Route("barista")
@PageTitle("Бариста · TxBox Coffee")
@Menu(title = "Бариста", order = 2)
public class BaristaView extends VerticalLayout implements AfterNavigationObserver {

    private final BaristaHttpService baristaService;
    private final UiClientAdapter client;
    private final Grid<TicketResponse> ticketsGrid = createTicketsGrid();

    public BaristaView(BaristaHttpService baristaService, UiClientAdapter client) {
        this.baristaService = baristaService;
        this.client = client;

        setPadding(true);
        setWidthFull();
        add(createHeader(), new H2("Очередь и история"), ticketsGrid);
    }

    @Override
    public void afterNavigation(AfterNavigationEvent event) {
        refresh();
    }

    private HorizontalLayout createHeader() {
        var refreshButton = new Button("Обновить", event -> refresh());
        var header = new HorizontalLayout(new H1("Бариста"), refreshButton);
        header.setWidthFull();
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        return header;
    }

    private void refresh() {
        try {
            ticketsGrid.setItems(client.call("Загрузка тикетов", baristaService::tickets));
        } catch (UiClientException exception) {
            client.showError(exception);
        }
    }

    private Grid<TicketResponse> createTicketsGrid() {
        var grid = new Grid<TicketResponse>();
        grid.addColumn(TicketResponse::ticketNo).setHeader("Тикет");
        grid.addColumn(ticket -> ticket.orderId().toString()).setHeader("Заказ");
        grid.addColumn(TicketResponse::status).setHeader("Статус");
        grid.addColumn(TicketResponse::createdAt).setHeader("Создан");
        grid.addColumn(ticket -> textOrDash(ticket.startedAt())).setHeader("Начат");
        grid.addColumn(ticket -> textOrDash(ticket.preparedAt())).setHeader("Завершён");
        grid.addColumn(ticket -> textOrDash(ticket.failureReason())).setHeader("Причина").setFlexGrow(1);
        grid.addComponentColumn(this::ticketActions).setHeader("Действия").setFlexGrow(1);
        grid.setAllRowsVisible(true);
        grid.setWidthFull();
        return grid;
    }

    private HorizontalLayout ticketActions(TicketResponse ticket) {
        var start = new Button("Начать", event -> performAction(
                "Начало приготовления", () -> baristaService.start(ticket.orderId())));
        start.setEnabled("QUEUED".equals(ticket.status()));

        var prepared = new Button("Готово", event -> performAction(
                "Завершение приготовления", () -> baristaService.prepared(ticket.orderId())));
        prepared.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        prepared.setEnabled("PREPARING".equals(ticket.status()));

        var fail = new Button("Ошибка", event -> openFailureDialog(ticket));
        fail.setEnabled("PREPARING".equals(ticket.status()));
        return new HorizontalLayout(start, prepared, fail);
    }

    private boolean performAction(String operation, Supplier<TicketResponse> action) {
        try {
            client.call(operation, action);
            Notification.show("Действие выполнено.");
            refresh();
            return true;
        } catch (UiClientException exception) {
            client.showError(exception);
            return false;
        }
    }

    private void openFailureDialog(TicketResponse ticket) {
        var dialog = new Dialog();
        dialog.setHeaderTitle("Ошибка приготовления · " + ticket.ticketNo());
        var reason = new TextArea("Причина ошибки");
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
        var confirm = new Button("Завершить с ошибкой", event -> {
            if (reason.getValue() == null || reason.getValue().isBlank()) {
                reason.setInvalid(true);
                reason.setErrorMessage("Укажите причину ошибки.");
                return;
            }
            var completed = performAction("Ошибка приготовления", () -> baristaService.fail(
                    ticket.orderId(), new ReasonRequest(reason.getValue().trim())));
            if (completed) {
                dialog.close();
            }
        });
        confirm.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        dialog.getFooter().add(cancel, confirm);
        dialog.open();
    }

    private static String textOrDash(Object value) {
        return value == null || value.toString().isBlank() ? "—" : value.toString();
    }
}
