/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public final Object lock = new Object();
    public final int[] arr = new int[1];
    public int value;

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero. */
    @Actor(id = 0)
    public void first() {
        arr[0] = arr[0] + 1;
        synchronized (lock) {
            value = arr[0];
        }
    }

    /** Executes fixed actor one. */
    @Actor(id = 1)
    public void second() {
        arr[0] = arr[0] + 1;
        synchronized (lock) {
            value = arr[0];
        }
    }

    /**
     * Checks both array increments.
     * @return whether both committed
     */
    @Check
    public boolean valid() {
        return arr[0] == 2;
    }
}
