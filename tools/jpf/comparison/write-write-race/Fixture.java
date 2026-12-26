/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero. */
    @Actor(id = 0)
    public void first() {
        value = 1;
    }

    /** Executes fixed actor one. */
    @Actor(id = 1)
    public void second() {
        value = 2;
    }
}
