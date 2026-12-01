package io.txbox.consumer.kafka.dispatcher;

import io.txbox.consumer.annotation.InboxEventHandler;
import io.txbox.consumer.annotation.InboxEventListener;
import io.txbox.consumer.kafka.configuration.InboxConfiguration;
import io.txbox.consumer.model.InboundEventContext;
import io.txbox.consumer.outcome.ProcessingOutcome;
import io.txbox.consumer.kafka.util.ProcessingOutcomeClassifier;
import io.txbox.core.event.DomainEventScanner;
import io.txbox.core.model.InboxMessage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.context.ApplicationContext;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.util.ClassUtils;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.stream.IntStream;

/**
 * Диспетчер событий: находит и вызывает handler-методы по типу события.
 *
 * <p>Инициализируется один раз при старте приложения ({@link #afterSingletonsInstantiated()}):
 * 1. Сканирует все бины с {@code @InboxEventListener} и индексирует их методы
 * по ключу {@code "source:eventType"}.
 * 2. Запускает {@link DomainEventScanner} по настроенным пакетам и строит
 * {@link #registeredTypes} — реестр {@code eventType → Class<?>}, который
 * используется при десериализации payload.
 *
 * <p>На обработку события:
 * 1. Ищет handlers по (source, eventType) включая wildcard {@code "*"}.
 * 2. Резолвит targetType из {@link #registeredTypes} по eventType сообщения
 * (если handler не объявил конкретный тип параметра).
 * 3. Десериализует payload через Jackson ObjectMapper в нужный тип.
 * 4. Вызывает handlers по порядку, заданному {@code @Order} на методе handler'а
 * (метод без {@code @Order} получает {@code Ordered.LOWEST_PRECEDENCE}).
 * 5. Классифицирует исключения через {@link ProcessingOutcomeClassifier}.
 */
@Slf4j
public class InboxEventDispatcher implements SmartInitializingSingleton {

    private final Map<String, List<HandlerMethod>> handlersIndex = new LinkedHashMap<>();

    /**
     * Реестр доменных событий: eventType → Class<?>.
     *
     * <p>Заполняется при старте через {@link DomainEventScanner}, который сканирует
     * classpath по настроенным пакетам и находит все классы/records с {@code @DomainEvent}.
     * Не требует, чтобы event-классы были Spring-бинами.
     *
     * <p>Ключ совпадает с eventType, который producer кладёт в заголовок
     * {@code txbox-event-type}: явное значение из {@code @DomainEvent.eventType()}
     * либо {@code getSimpleName()} класса.
     */
    private final Map<String, Class<?>> registeredTypes = new LinkedHashMap<>();

    private final ApplicationContext context;
    private final ObjectMapper objectMapper;
    private final InboxConfiguration properties;

    public InboxEventDispatcher(ApplicationContext context,
                                ObjectMapper objectMapper,
                                InboxConfiguration properties) {
        this.context = context;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /**
     * Инициализирует handlersIndex и registeredTypes.
     * Вызывается один раз Spring'ом после создания всех singleton-бинов —
     * listener'ы, созданные поздно в фазе инициализации контекста, также видны.
     */
    @Override
    public void afterSingletonsInstantiated() {
        initializeHandlers();
        initializeRegisteredTypes();
    }

    // ── Инициализация ────────────────────────────────────────────────────────

    /**
     * Сканирует бины с {@code @InboxEventListener} и строит handlersIndex.
     * User-класс резолвится через {@link ClassUtils#getUserClass(Object)} (CGLIB,
     * scoped proxies); для JDK-прокси обход идёт по интерфейсам прокси-класса,
     * так как аннотации {@code @InboxEventListener}/{@code @InboxEventHandler}
     * в этом сценарии стоят на интерфейсе.
     */
    private void initializeHandlers() {
        Map<String, Object> listeners = context.getBeansWithAnnotation(InboxEventListener.class);

        for (Object listener : listeners.values()) {
            Class<?> userClass = ClassUtils.getUserClass(listener);

            // ClassUtils.getUserClass не разворачивает java.lang.reflect.Proxy:
            // для JDK-прокси аннотации ищем на его интерфейсах.
            List<Class<?>> scanTargets = Proxy.isProxyClass(userClass)
                    ? List.of(userClass.getInterfaces())
                    : List.of(userClass);

            InboxEventListener listenerAnnotation = scanTargets.stream()
                    .map(type -> AnnotatedElementUtils.findMergedAnnotation(type, InboxEventListener.class))
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(null);
            if (listenerAnnotation == null) continue;

            String sourceFilter = listenerAnnotation.source();

            for (Class<?> targetClass : scanTargets) {
                registerHandlerMethods(listener, targetClass, sourceFilter);
            }
        }

        handlersIndex.values().forEach(list -> list.sort(Comparator.comparingInt(h -> h.order)));
    }

    /**
     * Регистрирует методы {@code targetClass}, помеченные {@code @InboxEventHandler}.
     *
     * <p>{@link MethodIntrospector#selectMethods} возвращает most-specific method:
     * bridge-методы generics-реализаций схлопываются к «своему» методу — двойной
     * регистрации нет; интерфейсные методы учитываются самим обходом.
     *
     * <p>Аннотация читается через {@link AnnotatedElementUtils#findMergedAnnotation}
     * (merged-аннотации): поддерживаются мета-аннотации, {@code @AliasFor} на
     * {@code eventType}/{@code idempotent}, а также аннотация, стоящая только на
     * интерфейсном «исходнике» метода.
     */
    private void registerHandlerMethods(Object listener, Class<?> targetClass, String sourceFilter) {
        Map<Method, InboxEventHandler> handlerMethods = MethodIntrospector.selectMethods(targetClass,
                (MethodIntrospector.MetadataLookup<InboxEventHandler>) method ->
                        resolveHandlerAnnotation(targetClass, method));

        handlerMethods.forEach((method, handlerAnnotation) -> {
            String eventType = handlerAnnotation.eventType();
            int order = resolveOrder(method);

            String indexKey = formatKey(sourceFilter, eventType);
            handlersIndex.computeIfAbsent(indexKey, k -> new ArrayList<>())
                    .add(new HandlerMethod(listener, method, order, handlerAnnotation.idempotent()));

            log.debug("Registered handler: source={}, eventType={}, method={}, order={}",
                    sourceFilter, eventType, method.getName(), order);
        });
    }

    /**
     * Читает merged-аннотацию {@code @InboxEventHandler} с метода
     * (мета-аннотации, {@code @AliasFor} на {@code eventType}/{@code idempotent}).
     * Если на самом методе аннотации нет, проверяет его интерфейсный «исходник»:
     * аннотация может стоять только на методе интерфейса — метод всё равно
     * должен зарегистрироваться.
     */
    private static InboxEventHandler resolveHandlerAnnotation(Class<?> targetClass, Method method) {
        InboxEventHandler annotation =
                AnnotatedElementUtils.findMergedAnnotation(method, InboxEventHandler.class);
        if (annotation != null) {
            return annotation;
        }
        for (Class<?> iface : targetClass.getInterfaces()) {
            Method interfaceMethod =
                    ClassUtils.getMethodIfAvailable(iface, method.getName(), method.getParameterTypes());
            if (interfaceMethod != null) {
                annotation = AnnotatedElementUtils.findMergedAnnotation(interfaceMethod, InboxEventHandler.class);
                if (annotation != null) {
                    return annotation;
                }
            }
        }
        return null;
    }

    /**
     * Порядок handler'а — {@code @Order} на методе; без {@code @Order} —
     * {@code Ordered.LOWEST_PRECEDENCE} (Spring-идиома «без аннотации — последним»).
     */
    private static int resolveOrder(Method method) {
        Order orderAnnotation = AnnotatedElementUtils.findMergedAnnotation(method, Order.class);
        return orderAnnotation != null ? orderAnnotation.value() : Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * Запускает {@link DomainEventScanner} и заполняет {@link #registeredTypes}.
     *
     * <p>Пакеты для сканирования берутся из {@code txbox.consumer.domain-event-base-packages}.
     * Если список пуст — используется fallback на {@code AutoConfigurationPackages},
     * которые регистрирует аннотация {@code @SpringBootApplication}.
     */
    private void initializeRegisteredTypes() {
        List<String> packages = resolveBasePackages();
        DomainEventScanner scanner = new DomainEventScanner(packages, getClass().getClassLoader());
        registeredTypes.putAll(scanner.scan());

        log.info("InboxEventDispatcher initialized: {} handler(s), {} domain type(s)",
                handlersIndex.values().stream().mapToLong(List::size).sum(),
                registeredTypes.size());
    }

    /**
     * Определяет пакеты для сканирования {@code @DomainEvent} классов.
     * Приоритет: явная конфигурация → AutoConfigurationPackages.
     */
    private List<String> resolveBasePackages() {
        List<String> configured = properties.domainEventBasePackages();
        if (!configured.isEmpty()) {
            return configured;
        }
        try {
            return AutoConfigurationPackages.get(context);
        } catch (IllegalStateException e) {
            log.warn("AutoConfigurationPackages not available; " +
                    "set txbox.consumer.domain-event-base-packages explicitly.");
            return List.of();
        }
    }

    // ── Диспетчеризация ──────────────────────────────────────────────────────

    /**
     * Диспетчеризирует сообщение к подходящим handlers'ам.
     * Возвращает первый non-Retryable исход или последний Retryable.
     */
    public ProcessingOutcome dispatch(InboxMessage message, InboundEventContext context) {
        return dispatch(message, context, false);
    }

    /**
     * Диспетчеризует сообщение с учётом признака «уже обработано».
     *
     * <p>{@code alreadyProcessed = true} означает, что сообщение с таким {@code messageId}
     * уже завершено в inbox (PROCESSED / FAILED / SKIPPED), но пришло повторно (другой
     * partition/offset: ребаланс, повторная публикация после {@code reclaimStale}).
     * В этом случае handlers с {@code @InboxEventHandler(idempotent = true)} пропускаются,
     * а handlers с {@code idempotent = false} выполняются как обычно.
     *
     * @param alreadyProcessed результат {@code InboxStore.wasProcessed(messageId)}
     */
    public ProcessingOutcome dispatch(InboxMessage message, InboundEventContext context,
                                      boolean alreadyProcessed) {
        List<HandlerMethod> handlers = findHandlers(message.source(), message.eventType());

        if (handlers.isEmpty()) {
            log.warn("No handlers found for source={}, eventType={}",
                    message.source(), message.eventType());
            return new ProcessingOutcome.Skipped(message.messageId(), "no handlers registered");
        }

        ProcessingOutcome lastOutcome = null;

        for (HandlerMethod handler : handlers) {
            try {
                if (alreadyProcessed && handler.idempotent) {
                    log.debug("Idempotent handler {} skipped: duplicate messageId={}",
                            handler.method.getName(), message.messageId());
                    continue;
                }

                invokeHandler(handler, message, context);
                // Успех позднего handler'а не должен затирать раннюю временную ошибку:
                // иначе сообщение подтвердится и потеряется, хотя один из handler'ов
                // не отработал. Повторная доставка безопасна: транзакция откатится
                // целиком, включая эффекты уже успешных handler'ов.
                if (!(lastOutcome instanceof ProcessingOutcome.Retryable)) {
                    lastOutcome = new ProcessingOutcome.Success(message.messageId());
                }

            } catch (Exception e) {
                // Method.invoke() оборачивает исключение handler'а в InvocationTargetException.
                // Классифицировать нужно настоящую причину: иначе IllegalArgumentException
                // превращается в Retryable, а Fatal становится недостижимым.
                Throwable cause = unwrap(e);
                lastOutcome = ProcessingOutcomeClassifier.classify(message.messageId(), cause);

                if (lastOutcome instanceof ProcessingOutcome.Fatal) {
                    log.error("Handler fatal error: {}", lastOutcome, cause);
                    break;
                }

                log.warn("Handler retryable error: messageId={}, handler={}",
                        message.messageId(), handler.method.getName(), cause);
            }
        }

        return lastOutcome != null ? lastOutcome
                : new ProcessingOutcome.Skipped(message.messageId(),
                alreadyProcessed ? "duplicate messageId" : "no successful handler");
    }

    // ── Вызов handler-метода ─────────────────────────────────────────────────

    /**
     * Собирает аргументы и вызывает handler-метод через reflection.
     *
     * <p>Для каждого параметра метода:
     * <ul>
     *   <li>{@link InboundEventContext} — подставляем напрямую;</li>
     *   <li>любой другой тип — десериализуем payload через {@link #deserializePayload}.</li>
     * </ul>
     */
    private void invokeHandler(HandlerMethod handler, InboxMessage message,
                               InboundEventContext context)
            throws InvocationTargetException, IllegalAccessException {

        Method method = handler.method;
        Class<?>[] paramTypes = method.getParameterTypes();
        Object[] args = new Object[paramTypes.length];

        IntStream.range(0, paramTypes.length).forEachOrdered(i -> args[i] = paramTypes[i] == InboundEventContext.class ? context : deserializePayload(message, paramTypes[i]));

        method.invoke(handler.listener, args);
    }

    /**
     * Десериализует payload сообщения в целевой тип.
     *
     * <p>Алгоритм:
     * <ol>
     *   <li>Если handler объявил конкретный тип (не {@code Object.class}) —
     *       используем его напрямую, не обращаясь к реестру.</li>
     *   <li>Если тип {@code Object.class} — ищем в {@link #registeredTypes}
     *       по {@code message.eventType()}.</li>
     *   <li>Если тип не найден — бросаем {@code IllegalStateException}.</li>
     * </ol>
     */
    private Object deserializePayload(InboxMessage message, Class<?> handlerParamType) {
        Class<?> targetType;

        if (handlerParamType != Object.class) {
            targetType = handlerParamType;
        } else {
            targetType = registeredTypes.get(message.eventType());
            if (targetType == null) {
                throw new IllegalStateException(
                        "No @DomainEvent class registered for eventType='" + message.eventType()
                                + "'. Annotate the event class with @DomainEvent and ensure its package "
                                + "is covered by txbox.consumer.domain-event-base-packages "
                                + "or @SpringBootApplication base package.");
            }
        }

        try {
            return objectMapper.readValue(message.payload(), targetType);
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Failed to deserialize payload for eventType='" + message.eventType()
                            + "', targetType=" + targetType.getName()
                            + ", messageId=" + message.messageId(), e);
        }
    }

    /**
     * Снимает обёртки рефлексии: {@code InvocationTargetException} несёт реальное
     * исключение handler'а в {@code getCause()}.
     */
    private static Throwable unwrap(Throwable e) {
        Throwable current = e;
        while (current instanceof InvocationTargetException ite && ite.getCause() != null) {
            current = ite.getCause();
        }
        return current;
    }

    private List<HandlerMethod> findHandlers(String source, String eventType) {
        // Ключи: точный source и "любой source" (пустой source у @InboxEventListener),
        // для каждого — точный eventType и wildcard "*".
        // LinkedHashSet: если source пуст, два набора ключей совпадают — не дублируем вызовы.
        Set<String> keys = new LinkedHashSet<>();
        keys.add(formatKey(source, eventType));
        keys.add(formatKey(source, "*"));
        keys.add(formatKey("", eventType));
        keys.add(formatKey("", "*"));

        List<HandlerMethod> result = new ArrayList<>();
        for (String key : keys) {
            List<HandlerMethod> found = handlersIndex.get(key);
            if (found != null) result.addAll(found);
        }
        // Порядок задаётся @Order на методе handler'а по всем найденным индексам (сортировка стабильная)
        result.sort(Comparator.comparingInt(HandlerMethod::order));
        return result;
    }

    private String formatKey(String source, String eventType) {
        return source + ":" + eventType;
    }

    private record HandlerMethod(Object listener, Method method, int order, boolean idempotent) {
    }
}
