/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public int data;
    public volatile int flag;
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero (volatile publisher). */
    @Actor(id = 0)
    public void first() {
        data = 7;
        flag = 1;
    }

    /** Executes fixed actor one (volatile subscriber). */
    @Actor(id = 1)
    public void second() {
        if (flag == 1) {
            value = data;
        }
    }
}
