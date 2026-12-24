package org.jahia.modules.llms.service;

import org.jahia.modules.llms.service.internal.RenderedPages;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Jahia keeps a rendered page with the discovery links of its head: when an operator switches the
 * Markdown versions or the discovery links on or off, the pages already rendered must be rendered again.
 */
class LlmsServiceRenderedPagesFlushTest {

    private static final String SERVE_PAGE_MARKDOWN = "servePageMarkdown";
    private static final String DISCOVERY_LINKS = "discoveryLinks";

    /** One call of the logger: its level, the reason it was given, and the exception, if any. */
    private record Logged(String level, String reason, Throwable cause) {
    }

    /** The configuration with its default values, but for the two settings a page is rendered with. */
    private static LlmsConfig config(boolean servePageMarkdown, boolean discoveryLinks) {
        return config(Map.of(SERVE_PAGE_MARKDOWN, servePageMarkdown, DISCOVERY_LINKS, discoveryLinks));
    }

    /** The configuration with its default values, but for the given ones. */
    private static LlmsConfig config(Map<String, Object> values) {
        return (LlmsConfig) Proxy.newProxyInstance(LlmsConfig.class.getClassLoader(), new Class<?>[] {LlmsConfig.class},
                (proxy, method, args) -> values.getOrDefault(method.getName(), method.getDefaultValue()));
    }

    /** A logger that keeps what it is told. */
    private static Logger recordingIn(List<Logged> logged) {
        return (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[] {Logger.class},
                (proxy, method, args) -> {
                    if (method.getReturnType() == boolean.class) {
                        return true;
                    }
                    if (method.getReturnType() == void.class) {
                        logged.add(new Logged(method.getName(), reasonIn(args), causeIn(args)));
                    }
                    return null;
                });
    }

    /** The first value given to the message of a logger call: here, the reason of the flush. */
    private static String reasonIn(Object[] args) {
        return args != null && args.length > 1 && args[1] instanceof String reason ? reason : null;
    }

    /** The exception among the arguments of a logger call, which may hold them in an array. */
    private static Throwable causeIn(Object[] args) {
        for (Object arg : args == null ? new Object[0] : args) {
            if (arg instanceof Throwable cause) {
                return cause;
            }
            if (arg instanceof Object[] nested && causeIn(nested) != null) {
                return causeIn(nested);
            }
        }
        return null;
    }

    private static LlmsService serviceCounting(AtomicInteger flushes) {
        return new LlmsService(new RenderedPages(flushes::incrementAndGet, recordingIn(new ArrayList<>())));
    }

    @Test
    void flushesTheRenderedPagesOnceWhenTheMarkdownVersionsAreSwitchedOff() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(true, true));

        // Act
        service.activate(config(false, true));

        // Assert
        assertThat(service.servesPageMarkdown()).isFalse();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void flushesTheRenderedPagesOnceWhenTheMarkdownVersionsAreSwitchedBackOn() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(false, true));

        // Act
        service.activate(config(true, true));

        // Assert
        assertThat(service.servesPageMarkdown()).isTrue();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void flushesTheRenderedPagesOnceWhenTheDiscoveryLinksAreSwitchedOff() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(true, true));

        // Act
        service.activate(config(true, false));

        // Assert
        assertThat(service.discoveryLinks()).isFalse();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void flushesTheRenderedPagesOnceWhenTheDiscoveryLinksAreSwitchedBackOn() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(true, false));

        // Act
        service.activate(config(true, true));

        // Assert
        assertThat(service.discoveryLinks()).isTrue();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void flushesOnlyOnceWhenBothSettingsChangeInTheSameUpdate() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(true, true));

        // Act
        service.activate(config(false, false));

        // Assert
        assertThat(service.servesPageMarkdown()).isFalse();
        assertThat(service.discoveryLinks()).isFalse();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void doesNotFlushWhenAnUpdateChangesNeitherSetting() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(Map.of(SERVE_PAGE_MARKDOWN, false, DISCOVERY_LINKS, true, "maxPages", 200)));

        // Act: another value of the configuration changes, then the same configuration comes again
        service.activate(config(Map.of(SERVE_PAGE_MARKDOWN, false, DISCOVERY_LINKS, true, "maxPages", 50)));
        service.activate(config(Map.of(SERVE_PAGE_MARKDOWN, false, DISCOVERY_LINKS, true, "maxPages", 50)));

        // Assert
        assertThat(service.servesPageMarkdown()).isFalse();
        assertThat(service.discoveryLinks()).isTrue();
        assertThat(flushes).hasValue(0);
    }

    @Test
    void doesNotFlushOnTheFirstConfigurationWhateverItsValues() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();

        // Act: a service that starts has no earlier value to compare with
        serviceCounting(flushes).activate(config(true, true));
        serviceCounting(flushes).activate(config(false, true));
        serviceCounting(flushes).activate(config(true, false));
        serviceCounting(flushes).activate(config(false, false));

        // Assert
        assertThat(flushes).hasValue(0);
    }

    @Test
    void appliesTheConfigurationAndLogsAnErrorWhenTheFlushFails() {
        // Arrange
        List<Logged> logged = new ArrayList<>();
        IllegalStateException failure = new IllegalStateException("cache manager is shut down");
        LlmsService service = new LlmsService(new RenderedPages(() -> {
            throw failure;
        }, recordingIn(logged)));
        service.activate(config(true, true));

        // Act and assert: the update of the configuration does not fail with the flush
        assertThatCode(() -> service.activate(config(true, false))).doesNotThrowAnyException();

        // Assert
        assertThat(service.discoveryLinks()).isFalse();
        assertThat(logged).containsExactly(new Logged("error", "discoveryLinks is now false", failure));
    }

    @Test
    void logsTheFlushItDidWithTheSettingThatChanged() {
        // Arrange
        List<Logged> logged = new ArrayList<>();
        LlmsService service = new LlmsService(new RenderedPages(() -> { }, recordingIn(logged)));
        service.activate(config(true, true));

        // Act
        service.activate(config(false, true));
        service.activate(config(false, false));

        // Assert
        assertThat(logged).containsExactly(
                new Logged("info", "servePageMarkdown is now false", null),
                new Logged("info", "discoveryLinks is now false", null));
    }

    @Test
    void logsBothSettingsWhenBothChangeInTheSameUpdate() {
        // Arrange
        List<Logged> logged = new ArrayList<>();
        LlmsService service = new LlmsService(new RenderedPages(() -> { }, recordingIn(logged)));
        service.activate(config(true, false));

        // Act
        service.activate(config(false, true));

        // Assert
        assertThat(logged).containsExactly(new Logged("info", "servePageMarkdown is now false, discoveryLinks is now true", null));
    }
}
