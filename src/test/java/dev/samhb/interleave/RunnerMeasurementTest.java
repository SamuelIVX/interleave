/** Heap growth and ordered source witnesses across resource interruptions. */
package dev.samhb.interleave;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.core.CutoffEvidence;
import dev.samhb.interleave.core.ResourceLimitReason;
import dev.samhb.interleave.format.SourceProgramLoader;
import dev.samhb.interleave.state.BitstateStore;
import dev.samhb.interleave.testsupport.TestPrograms;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RunnerMeasurementTest {
    /** Both exits report growth in used bytes and clamp shrinkage to zero. */
    @Test
    void sampledGrowthOnBothExits() {
        for (boolean partial : List.of(false, true)) {
            var runner = InterleaveRunner.builder().maxStates(partial ? 1 : 100).build();
            for (boolean growth : List.of(false, true)) {
                var total = new ArrayDeque<>(List.of(1000L, growth ? 1200L : 900L));
                var free = new ArrayDeque<>(List.of(700L, growth ? 550L : 800L));
                var requests = new AtomicInteger();
                var result = assertDoesNotThrow(() -> runner.run(
                        TestPrograms.independentFlags(),
                        () -> 0,
                        requests::incrementAndGet,
                        () -> {
                            assertEquals(1, requests.get());
                            return total.remove();
                        },
                        free::remove));
                assertEquals(partial, result.limitExceeded());
                assertEquals(growth ? 350L : 0L, result.heapDeltaBytes());
            }
        }
    }

    /** The third pass stops before revisiting either loop from the first two passes. */
    @Test
    void repeatedCutoffsKeepDiscoveryOrder() {
        var program = new SourceProgramLoader().load("""
            program guard { shared int x = 0;
              thread 0 { atomic { x = 1; } atomic { while (true) limit 0 {} } }
              thread 1 { atomic { while (true) limit 0 {} } }
            }
            """).program();
        var pass = new AtomicInteger();
        var runner = InterleaveRunner.builder()
                .strategy(Strategy.CONTEXT_BOUNDED)
                .maxPreemptions(2)
                .maxTime(Duration.ofMillis(3))
                .iterativeDeepening(true)
                .stateStoreFactory(() -> {
                    pass.incrementAndGet();
                    return new BitstateStore(1024, 2);
                })
                .build();
        var result = assertDoesNotThrow(() -> runner.run(program, pass::get));
        assertNotNull(result, "An interrupted search must return its partial result");
        assertEquals(ResourceLimitReason.MAX_TIME, result.resourceLimitReason());
        assertEquals(3, pass.get());
        var cutoffs = result.incompleteTraces().stream()
                .map(t -> t.evidence().cutoff())
                .toList();
        assertEquals(
                List.of(0, 1, 1), cutoffs.stream().map(CutoffEvidence::threadId).toList());
        assertEquals(
                List.of(
                        CutoffEvidence.Reason.LOOP_LIMIT,
                        CutoffEvidence.Reason.PREEMPTION_BOUND,
                        CutoffEvidence.Reason.LOOP_LIMIT),
                cutoffs.stream().map(CutoffEvidence::reason).toList());
        // At K=0 thread 1 reaches its loop from the root. At K=1 it first follows thread 0's write.
        assertEquals(List.of(), result.incompleteTraces().getLast().threadIds());
    }
}
