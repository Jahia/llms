package org.jahia.modules.llms.servlet;

import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletRequest;
import java.lang.reflect.Proxy;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownResponseTest {

    /** A request as Jahia gets it behind a proxy that sends its own internal host name. */
    private static HttpServletRequest request(String scheme, String host, int port) {
        return (HttpServletRequest) Proxy.newProxyInstance(MarkdownResponseTest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getScheme" -> scheme;
                    case "getServerName" -> host;
                    case "getServerPort" -> port;
                    default -> null;
                });
    }

    @Test
    void writesThePublicUrlSavedForTheSite() {
        HttpServletRequest internal = request("http", "site.internal.example", 80);
        assertThat(MarkdownResponse.originOf(internal, "https://www.example.com")).isEqualTo("https://www.example.com");
        assertThat(MarkdownResponse.originOf(internal, "https://www.example.com:8443")).isEqualTo("https://www.example.com:8443");
    }

    @Test
    void writesTheHostAskedWhenTheSiteSavedNoPublicUrl() {
        assertThat(MarkdownResponse.originOf(request("https", "www.example.com", 443), null)).isEqualTo("https://www.example.com");
        assertThat(MarkdownResponse.originOf(request("http", "localhost", 8080), null)).isEqualTo("http://localhost:8080");
    }

    @Test
    void ignoresASavedValueThatIsNotASchemeAHostAndAPort() {
        HttpServletRequest asked = request("https", "www.example.com", 443);
        for (String base : new String[]{"", "www.example.com", "https://www.example.com/", "https://www.example.com/path",
                "javascript:alert(1)", "https://user@www.example.com"}) {
            assertThat(MarkdownResponse.originOf(asked, base)).as(base).isEqualTo("https://www.example.com");
        }
    }
}
