/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public volatile int flag0;
    public volatile int flag1;
    public volatile int turn;
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero (loop-free Peterson SC mutual-exclusion check). */
    @Actor(id = 0)
    public void first() {
        flag0 = 1;
        turn = 1;
        if (!(flag1 == 1 && turn == 1)) {
            value++;
        }
    }

    /** Executes fixed actor one (loop-free Peterson SC mutual-exclusion check). */
    @Actor(id = 1)
    public void second() {
        flag1 = 1;
        turn = 0;
        if (!(flag0 == 1 && turn == 0)) {
            value++;
        }
    }
}
