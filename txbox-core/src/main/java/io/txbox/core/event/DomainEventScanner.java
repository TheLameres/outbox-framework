package io.txbox.core.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Сканирует classpath в заданных пакетах и строит реестр доменных событий:
 * {@code eventType → Class<?>}.
 *
 * <p>Обнаруживает все классы и records, помеченные {@link DomainEvent}, без
 * каких-либо требований к Spring-контексту для самих классов событий. Это
 * позволяет использовать plain records и value objects как события без
 * аннотации {@code @Component}.
 *
 * <p>Сканер намеренно изолирован от {@code ApplicationContext} — его можно
 * протестировать в unit-тестах без поднятия Spring-контекста.
 *
 * <p>Норма — явный уникальный {@code @DomainEvent.eventType()}; правило совпадает
 * с {@code OutboxTemplate.resolveEventType()}. Для legacy-событий с пустым
 * {@code eventType} поддерживается fallback на {@code getSimpleName()} класса.
 *
 * <p>При коллизии (два класса с одинаковым eventType) первый найденный
 * выигрывает и логируется предупреждение. Явный {@code eventType} в аннотации
 * позволяет разрешить конфликт без переименования классов.
 *
 * <pre>{@code
 * var scanner = new DomainEventScanner(
 *         List.of("io.myservice.events"),
 *         getClass().getClassLoader());
 * Map<String, Class<?>> types = scanner.scan();
 * // types → {"OrderCreated" → OrderCreated.class, ...}
 * }</pre>
 */
@Slf4j
public class DomainEventScanner {

    private final List<String> basePackages;
    private final ClassLoader classLoader;

    public DomainEventScanner(List<String> basePackages, ClassLoader classLoader) {
        this.basePackages = List.copyOf(basePackages);
        this.classLoader = classLoader;
    }

    /**
     * Запускает сканирование и возвращает неизменяемый реестр типов.
     *
     * @return Map&lt;eventType, Class&lt;?&gt;&gt; — все найденные @DomainEvent классы
     */
    public Map<String, Class<?>> scan() {
        var result = new LinkedHashMap<String, Class<?>>();

        // useDefaultFilters=false: отключаем стандартные фильтры (@Component и т.д.),
        // чтобы сканировать только то, что явно добавим ниже.
        var provider = new ClassPathScanningCandidateComponentProvider(false);
        provider.addIncludeFilter(new AnnotationTypeFilter(DomainEvent.class));

        for (String basePackage : basePackages) {
            var candidates = provider.findCandidateComponents(basePackage);

            for (BeanDefinition bd : candidates) {
                var className = bd.getBeanClassName();
                if (className == null) continue;

                try {
                    // initialize=false: не вызывать static-блоки — безопасно
                    // для records и immutable value objects без static state.
                    var clazz = Class.forName(className, false, classLoader);

                    var annotation = clazz.getAnnotation(DomainEvent.class);
                    if (annotation == null) continue;

                    var eventType = annotation.eventType().isBlank()
                            ? clazz.getSimpleName()
                            : annotation.eventType();

                    if (result.containsKey(eventType)) {
                        log.warn(
                                "DomainEvent type collision: eventType='{}' already registered " +
                                "as {}. Ignoring {}. " +
                                "Use @DomainEvent(eventType=\"...\") to disambiguate.",
                                eventType,
                                result.get(eventType).getName(),
                                clazz.getName());
                        continue;
                    }

                    result.put(eventType, clazz);
                    log.debug("Registered domain event type: eventType={}, class={}",
                            eventType, clazz.getName());

                } catch (ClassNotFoundException e) {
                    log.error("Failed to load @DomainEvent class: {}", className, e);
                }
            }
        }

        log.debug("DomainEventScanner: found {} type(s) in packages {}", result.size(), basePackages);

        return Collections.unmodifiableMap(result);
    }
}
