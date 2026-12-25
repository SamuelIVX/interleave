/** Source replay checks the omitted occurrence at the current program counter. */
package dev.samhb.interleave.search;

import static org.junit.jupiter.api.Assertions.*;

import dev.samhb.interleave.core.*;
import dev.samhb.interleave.format.SourceProgramLoader;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SourceCutoffPositionTest {
    /** After 0,1 the second switch exceeds K=1 and omits the second occurrence on thread 0. */
    @Test
    void repeatedActionUsesActualPosition() {
        var source = new SourceProgramLoader().load("""
            program switches { shared int x = 0;
              thread 0 { repeat 2 { atomic { x = x + 1; } } }
              thread 1 { repeat 2 { atomic { x = x + 1; } } }
            }
            """).program();
        var occurrences = source.threads().getFirst().steps();
        var step = new RepeatedStep(occurrences);
        var thread = new ModelThread(0, List.of(step, step));
        var program = new Program(
                source.initialConfiguration().state(),
                List.of(thread, source.threads().get(1)),
                source.sourceDigest());
        var second = step.metadata(1);
        assertNotEquals(step.metadata(0).expansionPath(), second.expansionPath());
        var cutoff = new CutoffEvidence(
                CutoffEvidence.Reason.PREEMPTION_BOUND, 0, 1, 1, null, second.source(), second.expansionPath());
        var trace = Trace.create(
                program,
                List.of(0, 1),
                List.of(StepOutcome.ADVANCED, StepOutcome.ADVANCED),
                TraceOutcome.INCOMPLETE,
                null,
                cutoff);
        var end = assertDoesNotThrow(() -> new TraceReplayer().replay(program, trace));
        assertEquals(List.of(1, 1), end.programCounters());
    }

    /** Shares one action across two occurrences with distinct repeat metadata.
     * @param occurrences compiler-expanded copies of the same increment */
    private record RepeatedStep(List<Step> occurrences) implements SourceStep {
        /** {@inheritDoc} */
        @Override
        public Set<MemoryLocation> reads() {
            return occurrences.getFirst().reads();
        }
        /** {@inheritDoc} */
        @Override
        public Set<MemoryLocation> writes() {
            return occurrences.getFirst().writes();
        }
        /** {@inheritDoc} */
        @Override
        public boolean enabled(SharedState state) {
            return occurrences.getFirst().enabled(state);
        }
        /** {@inheritDoc} */
        @Override
        public ExecutedStep metadata(int pc) {
            return ((SourceStep) occurrences.get(pc)).metadata(pc);
        }
        /** {@inheritDoc} */
        @Override
        public StepTransition transition(
                List<ModelThread> threads, Configuration parent, int threadId, SharedState scratch) {
            int pc = parent.programCounters().get(threadId);
            return ((SourceStep) occurrences.get(pc)).transition(threads, parent, threadId, scratch);
        }
    }
}
