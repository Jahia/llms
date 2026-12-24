package org.jahia.modules.llms.service.internal;

import org.jahia.services.cache.CacheHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The pages Jahia keeps rendered on this node: its HTML output cache. A page is kept with the discovery
 * links of its {@code <head>}, so a setting those links are written from has no effect on a kept page.
 */
public final class RenderedPages {

    private static final Logger LOGGER = LoggerFactory.getLogger(RenderedPages.class);

    private final Runnable flush;
    private final Logger logger;

    /**
     * The pages Jahia keeps on this node, and only on this one: a change of the configuration reaches
     * every node of a cluster, and each node then drops its own pages. A flush sent to the cluster from
     * every node would run once per node on each of them.
     */
    public RenderedPages() {
        this(() -> CacheHelper.flushOutputCaches(false), LOGGER);
    }

    /**
     * @param flush  drops every kept page
     * @param logger where a flush, done or failed, is reported
     */
    public RenderedPages(Runnable flush, Logger logger) {
        this.flush = flush;
        this.logger = logger;
    }

    /**
     * Drops every kept page, so that each one is rendered again when it is next asked for. Never throws:
     * what calls it has applied a setting, and a flush that fails must not undo that.
     *
     * @param reason what changed, for the log
     */
    public void forget(String reason) {
        try {
            flush.run();
            logger.info("HTML output cache flushed on this node: {}", reason);
        } catch (RuntimeException e) {
            logger.error("Could not flush the HTML output cache ({}): the pages already rendered keep the links "
                    + "they have until Jahia renders them again. Flush the HTML output caches in Tools > Cache management.", reason, e);
        }
    }
}
