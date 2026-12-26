/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public static final Object LOCK = new Object();
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero. */
    @Actor(id = 0)
    public void first() {
        synchronized (LOCK) {
            value++;
        }
    }

    /** Executes fixed actor one. */
    @Actor(id = 1)
    public void second() {
        synchronized (LOCK) {
            value++;
        }
    }
}
