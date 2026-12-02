package io.txbox.consumer.kafka.dispatcher;

import io.txbox.consumer.annotation.InboxEventHandler;
import io.txbox.consumer.annotation.InboxEventListener;
import io.txbox.consumer.kafka.configuration.InboxConfiguration;
import io.txbox.consumer.kafka.configuration.InboxKafkaConfiguration;
import io.txbox.consumer.model.InboundEventContext;
import io.txbox.consumer.outcome.ProcessingOutcome;
import io.txbox.core.event.DomainEvent;
import io.txbox.core.model.InboxMessage;
import io.txbox.core.model.MessagePosition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.annotation.AliasFor;
import org.springframework.core.annotation.Order;
import tools.jackson.databind.json.JsonMapper;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class InboxEventDispatcherTest {

    static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());

    @DomainEvent
    public record Ping(String text) {
    }

    /** Слушатель без source — «принимать от всех». */
    @InboxEventListener
    public static class AnySourceListener {
        @InboxEventHandler(eventType = "Ping")
        public void onPing(Ping e) {
            CALLS.add("any:" + e.text());
        }
    }

    /** Слушатель с конкретным source. */
    @InboxEventListener(source = "Order")
    public static class OrderListener {
        @InboxEventHandler(eventType = "Ping")
        @Order(1)
        public void onPing(Ping e, InboundEventContext ctx) {
            CALLS.add("order:" + e.text());
        }

        @InboxEventHandler(eventType = "*")
        @Order(2)
        public void onAnything(InboundEventContext ctx) {
            CALLS.add("order-wildcard");
        }
    }

    @InboxEventListener(source = "Stock")
    public static class IdempotenceListener {
        @InboxEventHandler(eventType = "Ping", idempotent = true)
        @Order(1)
        public void guarded(Ping e) {
            CALLS.add("guarded");
        }

        @InboxEventHandler(eventType = "Ping", idempotent = false)
        @Order(2)
        public void always(Ping e) {
            CALLS.add("always");
        }
    }

    /** Слушатель, чьи handler'ы бросают исключения разных видов. */
    @InboxEventListener(source = "Boom")
    public static class FailingListener {
        @InboxEventHandler(eventType = "Ping")
        @Order(1)
        public void permanent(Ping e) {
            throw new IllegalArgumentException("bad input");
        }
    }

    @InboxEventListener(source = "Flaky")
    public static class TransientListener {
        @InboxEventHandler(eventType = "Ping")
        public void transientFailure(Ping e) {
            throw new RuntimeException("db hiccup");
        }
    }

    /** Handler без @Order должен выполняться после handler'а с @Order. */
    @InboxEventListener(source = "Ordering")
    public static class DefaultOrderListener {
        @InboxEventHandler(eventType = "Ping")
        @Order(1)
        public void ordered(Ping e) {
            CALLS.add("ordering:ordered");
        }

        @InboxEventHandler(eventType = "Ping")
        public void unordered(Ping e) {
            CALLS.add("ordering:unordered");
        }
    }

    /** Generics-интерфейс с handler-методом (компилятор генерирует bridge-метод). */
    public interface GenericEventApi<T> {
        @InboxEventHandler(eventType = "Ping")
        void handle(T event);
    }

    @InboxEventListener(source = "Generic")
    public static class GenericPingListener implements GenericEventApi<Ping> {
        @Override
        public void handle(Ping event) {
            CALLS.add("generic:" + event.text());
        }
    }

    /** Составная аннотация, мета-аннотированная @InboxEventHandler, с @AliasFor на eventType. */
    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @InboxEventHandler(eventType = "")
    public @interface PingHandler {
        @AliasFor(annotation = InboxEventHandler.class, attribute = "eventType")
        String value();
    }

    @InboxEventListener(source = "Meta")
    public static class MetaAnnotatedListener {
        @PingHandler("Ping")
        public void onPing(Ping e) {
            CALLS.add("meta:" + e.text());
        }
    }

    /** Интерфейс JDK-прокси: аннотации стоят на интерфейсе. */
    @InboxEventListener(source = "Proxy")
    public interface ProxyListenerApi {
        @InboxEventHandler(eventType = "Ping")
        void onPing(Ping e);
    }

    /** Plain-класс: реализация в классе, аннотация @InboxEventHandler только на интерфейсном методе. */
    public interface InterfaceApi {
        @InboxEventHandler(eventType = "Ping")
        void handle(Ping e);
    }

    @InboxEventListener(source = "Iface")
    public static class InterfaceMethodListener implements InterfaceApi {
        @Override
        public void handle(Ping e) {
            CALLS.add("iface:" + e.text());
        }
    }

    /** Поздно создаваемый (@Lazy) listener — регистрируется в afterSingletonsInstantiated. */
    @InboxEventListener(source = "Late")
    public static class LateListener {
        @InboxEventHandler(eventType = "Ping")
        public void onPing(Ping e) {
            CALLS.add("late:" + e.text());
        }
    }

    @Configuration
    static class Cfg {
        @Bean AnySourceListener anySourceListener() { return new AnySourceListener(); }
        @Bean OrderListener orderListener() { return new OrderListener(); }
        @Bean IdempotenceListener idempotenceListener() { return new IdempotenceListener(); }
        @Bean FailingListener failingListener() { return new FailingListener(); }
        @Bean TransientListener transientListener() { return new TransientListener(); }
        @Bean DefaultOrderListener defaultOrderListener() { return new DefaultOrderListener(); }
        @Bean GenericPingListener genericPingListener() { return new GenericPingListener(); }
        @Bean MetaAnnotatedListener metaAnnotatedListener() { return new MetaAnnotatedListener(); }

        @Bean ProxyListenerApi proxyListener() {
            ProxyListenerApi target = e -> CALLS.add("proxy:" + e.text());
            return (ProxyListenerApi) Proxy.newProxyInstance(
                    ProxyListenerApi.class.getClassLoader(),
                    new Class<?>[]{ProxyListenerApi.class},
                    (proxy, method, args) -> method.invoke(target, args));
        }

        @Bean InterfaceMethodListener interfaceMethodListener() { return new InterfaceMethodListener(); }
        @Bean @Lazy LateListener lateListener() { return new LateListener(); }
    }

    InboxEventDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        CALLS.clear();
        var ctx = new AnnotationConfigApplicationContext(Cfg.class);
        InboxConfiguration cfg = new InboxConfiguration() {
            @Override public InboxKafkaConfiguration kafka() { return null; }
            @Override public List<String> domainEventBasePackages() {
                return List.of("io.txbox.consumer.kafka.dispatcher");
            }
        };
        dispatcher = new InboxEventDispatcher(ctx, JsonMapper.builder().build(), cfg);
        dispatcher.afterSingletonsInstantiated();
    }

    private static InboxMessage msg(String source) {
        return new InboxMessage(UUID.randomUUID(), source, "id-1", "Ping",
                "{\"text\":\"hi\"}", new LinkedHashMap<>(), Instant.now(), Instant.now(),
                new MessagePosition.Kafka(0, 1L));
    }

    private static InboundEventContext ctx(InboxMessage m) {
        return new InboundEventContext(m.messageId(), m.source(), m.sourceId(), m.eventType(),
                m.headers(), m.timestamp(), m.receivedAt());
    }

    // ---- Баг №1: @InboxEventListener без source ---------------------------------------

    @Test
    void listenerWithoutSource_receivesEventsFromAnySource() {
        var m = msg("Payment");   // ни один из listeners не объявляет source = "Payment"

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).containsExactly("any:hi");
    }

    @Test
    void exactSourceAndAnySourceHandlers_bothInvoked_orderedByOrder() {
        var m = msg("Order");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).containsExactlyInAnyOrder("any:hi", "order:hi", "order-wildcard");
        assertThat(CALLS.indexOf("order:hi")).isLessThan(CALLS.indexOf("order-wildcard"));
    }

    // ---- Порядок: @Order на методе, без @Order — LOWEST_PRECEDENCE ---------------------

    @Test
    void handlerWithoutOrder_runsAfterOrderedHandler() {
        var m = msg("Ordering");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).contains("ordering:ordered", "ordering:unordered");
        assertThat(CALLS.indexOf("ordering:ordered")).isLessThan(CALLS.indexOf("ordering:unordered"));
    }

    // ---- Баг №2: idempotent=true должен реально работать ------------------------------

    @Test
    void duplicate_skipsIdempotentHandlers_runsNonIdempotent() {
        var m = msg("Stock");

        var outcome = dispatcher.dispatch(m, ctx(m), true);

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).doesNotContain("guarded").contains("always");
    }

    @Test
    void firstDelivery_runsAllHandlers() {
        var m = msg("Stock");

        dispatcher.dispatch(m, ctx(m), false);

        assertThat(CALLS).contains("guarded", "always");
    }

    @Test
    void duplicate_whenAllHandlersIdempotent_isSkipped() {
        var m = msg("Payment");   // только any:Ping (idempotent по умолчанию)

        var outcome = dispatcher.dispatch(m, ctx(m), true);

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Skipped.class);
        assertThat(CALLS).isEmpty();
    }

    @Test
    void noHandlers_isSkipped() {
        var m = new InboxMessage(UUID.randomUUID(), "X", "1", "Unknown", "{}",
                new LinkedHashMap<>(), Instant.now(), Instant.now(), new MessagePosition.Kafka(0, 1L));
        assertThat(dispatcher.dispatch(m, ctx(m))).isInstanceOf(ProcessingOutcome.Skipped.class);
    }

    // ---- Исключение handler'а должно классифицироваться по причине, а не по обёртке --

    @Test
    void permanentHandlerFailure_isFatal_notRetryable() {
        var m = msg("Boom");

        var outcome = dispatcher.dispatch(m, ctx(m));

        // Method.invoke() оборачивает IllegalArgumentException в InvocationTargetException.
        // Без раскрытия обёртки классификатор вернул бы Retryable.
        assertThat(outcome).isInstanceOf(ProcessingOutcome.Fatal.class);
    }

    @Test
    void transientHandlerFailure_isRetryable() {
        var m = msg("Flaky");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Retryable.class);
    }

    // ---- Прокси-/мета-аннотационная устойчивость ---------------------------------------

    @Test
    void genericInterfaceHandler_registeredOnce_bridgeNotDuplicated() {
        var m = msg("Generic");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(Collections.frequency(CALLS, "generic:hi")).isEqualTo(1);
    }

    @Test
    void metaAnnotationWithAliasFor_resolvesEventType() {
        var m = msg("Meta");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).contains("meta:hi");
    }

    @Test
    void jdkProxyListener_handlersRegisteredFromInterface() {
        var m = msg("Proxy");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).contains("proxy:hi");
    }

    @Test
    void handlerAnnotationOnInterfaceMethod_registeredOnTargetBean() {
        var m = msg("Iface");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).contains("iface:hi");
    }

    @Test
    void lateCreatedListener_registeredByFirstDispatch() {
        var m = msg("Late");

        var outcome = dispatcher.dispatch(m, ctx(m));

        assertThat(outcome).isInstanceOf(ProcessingOutcome.Success.class);
        assertThat(CALLS).contains("late:hi");
    }
}
