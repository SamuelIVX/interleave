/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public volatile int flag0;
    public volatile int flag1;
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero (loop-free Dekker SC mutual-exclusion check). */
    @Actor(id = 0)
    public void first() {
        flag0 = 1;
        if (flag1 == 0) {
            value++;
        }
    }

    /** Executes fixed actor one (loop-free Dekker SC mutual-exclusion check). */
    @Actor(id = 1)
    public void second() {
        flag1 = 1;
        if (flag0 == 0) {
            value++;
        }
    }
}
