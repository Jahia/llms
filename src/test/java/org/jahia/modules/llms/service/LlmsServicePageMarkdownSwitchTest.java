package org.jahia.modules.llms.service;

import org.jahia.modules.llms.service.internal.RenderedPages;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Jahia keeps a rendered page with the link to its Markdown version: when an operator switches the
 * Markdown versions on or off, the pages already rendered must be rendered again.
 */
class LlmsServicePageMarkdownSwitchTest {

    /** One call of the logger: its level, and the exception it was given, if any. */
    private record Logged(String level, Throwable cause) {
    }

    /** The configuration with its default values, but for the switch of the Markdown versions. */
    private static LlmsConfig config(boolean servePageMarkdown) {
        return config(servePageMarkdown, true);
    }

    private static LlmsConfig config(boolean servePageMarkdown, boolean discoveryLinks) {
        return (LlmsConfig) Proxy.newProxyInstance(LlmsConfig.class.getClassLoader(), new Class<?>[] {LlmsConfig.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "servePageMarkdown" -> servePageMarkdown;
                    case "discoveryLinks" -> discoveryLinks;
                    default -> method.getDefaultValue();
                });
    }

    /** A logger that keeps what it is told. */
    private static Logger recordingIn(List<Logged> logged) {
        return (Logger) Proxy.newProxyInstance(Logger.class.getClassLoader(), new Class<?>[] {Logger.class},
                (proxy, method, args) -> {
                    if (method.getReturnType() == boolean.class) {
                        return true;
                    }
                    if (method.getReturnType() == void.class) {
                        logged.add(new Logged(method.getName(), causeIn(args)));
                    }
                    return null;
                });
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
        service.activate(config(true));

        // Act
        service.activate(config(false));

        // Assert
        assertThat(service.servesPageMarkdown()).isFalse();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void flushesTheRenderedPagesOnceWhenTheMarkdownVersionsAreSwitchedBackOn() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(false));

        // Act
        service.activate(config(true));

        // Assert
        assertThat(service.servesPageMarkdown()).isTrue();
        assertThat(flushes).hasValue(1);
    }

    @Test
    void doesNotFlushWhenTheConfigurationIsUpdatedWithTheSameSwitch() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();
        LlmsService service = serviceCounting(flushes);
        service.activate(config(false, true));

        // Act: another value of the configuration changes, the switch does not
        service.activate(config(false, false));
        service.activate(config(false, false));

        // Assert
        assertThat(service.discoveryLinks()).isFalse();
        assertThat(flushes).hasValue(0);
    }

    @Test
    void doesNotFlushOnTheFirstConfigurationWhateverItsValue() {
        // Arrange
        AtomicInteger flushes = new AtomicInteger();

        // Act: a service that starts has no earlier value to compare with
        serviceCounting(flushes).activate(config(true));
        serviceCounting(flushes).activate(config(false));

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
        service.activate(config(true));

        // Act and assert: the update of the configuration does not fail with the flush
        assertThatCode(() -> service.activate(config(false))).doesNotThrowAnyException();

        // Assert
        assertThat(service.servesPageMarkdown()).isFalse();
        assertThat(logged).containsExactly(new Logged("error", failure));
    }

    @Test
    void logsTheFlushItDidAtInfoLevel() {
        // Arrange
        List<Logged> logged = new ArrayList<>();
        LlmsService service = new LlmsService(new RenderedPages(() -> { }, recordingIn(logged)));
        service.activate(config(true));

        // Act
        service.activate(config(false));

        // Assert
        assertThat(logged).containsExactly(new Logged("info", null));
    }
}
