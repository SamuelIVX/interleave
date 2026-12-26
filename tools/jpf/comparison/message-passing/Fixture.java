/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public int data;
    public int ready;
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero (producer). */
    @Actor(id = 0)
    public void first() {
        data = 42;
        ready = 1;
    }

    /** Executes fixed actor one (consumer). */
    @Actor(id = 1)
    public void second() {
        if (ready == 1) {
            value = data;
        }
    }
}
