package io.txbox.payment.ui;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Unit;
import com.vaadin.flow.component.applayout.AppLayout;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.Scroller;
import com.vaadin.flow.component.orderedlayout.ScrollerVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.sidenav.SideNav;
import com.vaadin.flow.component.sidenav.SideNavItem;
import com.vaadin.flow.router.Layout;

@Layout
public class MainLayout extends AppLayout {

    public MainLayout() {
        // shortcut: UI без авторизации рассчитан на локальное демо; добавить security перед публичным развёртыванием.
        setPrimarySection(Section.DRAWER);
        addToDrawer(createHeader(), createNavigation(), createFooter());
    }

    private Component createHeader() {
        var title = new Span("TxBox Payment");
        var header = new HorizontalLayout(title);
        header.setAlignItems(FlexComponent.Alignment.CENTER);
        header.setPadding(true);
        return header;
    }

    private Component createNavigation() {
        var nav = new SideNav();
        nav.setMinWidth(200, Unit.PIXELS);
        // Пункты по путям, а не по классам вьюх.
        nav.addItem(new SideNavItem("Платежи", "payments"));
        nav.addItem(new SideNavItem("Счета", "accounts"));
        nav.addItem(new SideNavItem("Провайдер", "provider"));
        var scroller = new Scroller(nav);
        scroller.addThemeVariants(ScrollerVariant.OVERFLOW_INDICATORS);
        return scroller;
    }

    private Component createFooter() {
        var footer = new VerticalLayout(new Span("Payment demo · ручное обновление"));
        footer.setAlignItems(FlexComponent.Alignment.CENTER);
        return footer;
    }
}
