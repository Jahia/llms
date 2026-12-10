package org.jahia.modules.llms.service;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class KeptJobsTest {

    private static final long LIFETIME = TimeUnit.MINUTES.toNanos(15);

    private static GenerationJob add(Map<String, GenerationJob> kept, String id, boolean finished) {
        GenerationJob job = new GenerationJob(id, "a");
        if (finished) {
            job.fail("done");
        }
        kept.put(id, job);
        return job;
    }

    @Test
    void keepsEverythingUnderTheCap() {
        Map<String, GenerationJob> kept = new ConcurrentHashMap<>();
        for (int i = 0; i < 4; i++) {
            add(kept, "f" + i, true);
        }
        LlmsService.forgetOldJobs(kept, LIFETIME, 10);
        assertThat(kept).hasSize(4);
    }

    @Test
    void makesRoomForOneMoreByForgettingTheOldestFinishedFirst() {
        Map<String, GenerationJob> kept = new ConcurrentHashMap<>();
        for (int i = 0; i < 15; i++) {
            add(kept, "f" + i, true);
        }
        LlmsService.forgetOldJobs(kept, LIFETIME, 10);
        // Room for the job about to be added: at most cap - 1 are left, and the oldest are the ones gone.
        assertThat(kept).hasSize(9);
        assertThat(kept.keySet()).doesNotContain("f0", "f1", "f2", "f3", "f4", "f5");
        assertThat(kept.keySet()).contains("f14", "f13", "f12");
    }

    @Test
    void neverForgetsAGenerationThatIsStillRunning() {
        Map<String, GenerationJob> kept = new ConcurrentHashMap<>();
        for (int i = 0; i < 12; i++) {
            add(kept, "r" + i, false);
        }
        LlmsService.forgetOldJobs(kept, LIFETIME, 10);
        assertThat(kept).hasSize(12);
    }

    @Test
    void forgetsFinishedOnesAroundTheRunningOnes() {
        Map<String, GenerationJob> kept = new ConcurrentHashMap<>();
        for (int i = 0; i < 3; i++) {
            add(kept, "r" + i, false);
        }
        for (int i = 0; i < 12; i++) {
            add(kept, "f" + i, true);
        }
        LlmsService.forgetOldJobs(kept, LIFETIME, 10);
        assertThat(kept).hasSize(9);
        assertThat(kept.keySet()).contains("r0", "r1", "r2");
    }

    @Test
    void stillForgetsWhatIsPastItsLifetime() {
        Map<String, GenerationJob> kept = new ConcurrentHashMap<>();
        add(kept, "old", true);
        LlmsService.forgetOldJobs(kept, -1, 10);
        assertThat(kept).isEmpty();
    }
}
