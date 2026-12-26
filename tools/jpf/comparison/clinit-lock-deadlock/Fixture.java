/** Shared actor bytes loaded by both checkers; no host execution by Interleave. */
import dev.samhb.interleave.bytecode.*;

@Model
public class Fixture {
    public static final Object A = new Object();
    public static final Object B = new Object();

    /** Creates the shared fixture. */
    public Fixture() {}

    /** Executes fixed actor zero. */
    @Actor(id = 0)
    public void first() {
        synchronized (A) {
            synchronized (B) {}
        }
    }

    /** Executes fixed actor one. */
    @Actor(id = 1)
    public void second() {
        synchronized (B) {
            synchronized (A) {}
        }
    }
}
