package org.jahia.modules.llms.render;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiscoveryLinksFilterTest {

    /** AggregateCacheFilter of Jahia core. */
    private static final float HTML_CACHE = 16f;
    /** SeoUrlFilter of site-settings-seo. */
    private static final float SEO_URLS = 16.2f;

    /**
     * Issue #43: when this filter ran before SeoUrlFilter, its rel="alternate" link made that filter
     * skip the canonical and hreflang links of every page.
     */
    @Test
    void runsAfterTheSeoFilterAndInsideTheHtmlCache() {
        assertThat(DiscoveryLinksFilter.PRIORITY).isGreaterThan(HTML_CACHE).isLessThan(SEO_URLS);
    }
}
