/** Bounded strong-CAS retry example under Interleave's sequentially consistent profile. */
package examples.bytecode;

import dev.samhb.interleave.bytecode.Actor;
import dev.samhb.interleave.bytecode.Check;
import dev.samhb.interleave.bytecode.Model;
import java.util.concurrent.atomic.AtomicInteger;

/** Both fixed actors increment once; contention may exhaust the selected instruction allowance. */
@Model
public class AtomicCounter {
    /** Shared modeled atomic payload, initialized through interpreted setup. */
    private final AtomicInteger count;

    /** Creates the atomic through the supported interpreted constructor. */
    public AtomicCounter() { count=new AtomicInteger(); }

    /** Increments once using a strong compare-and-set retry loop. */
    @Actor(id=0)
    public void first() { increment(); }

    /** Competes for the same payload through the same interpreted helper. */
    @Actor(id=1)
    public void second() { increment(); }

    /** Retries until this actor's update commits or its instruction budget ends the prefix. */
    private void increment() {
        int previous;
        do { previous=count.get(); } while(!count.compareAndSet(previous,previous+1));
    }

    /** Checks the final value after both actors return normally.
     * @return whether both increments committed */
    @Check
    public boolean correct() { return count.get()==2; }
}
