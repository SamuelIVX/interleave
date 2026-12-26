package template;

import dev.samhb.interleave.bytecode.Actor;
import dev.samhb.interleave.bytecode.Check;
import dev.samhb.interleave.bytecode.Model;

/** Minimal starter model demonstrating a nonatomic lost update. */
@Model
public final class MyCounterModel {
    /** Shared counter initialized during setup. */
    public int counter;

    /** Creates the initial fixture state. */
    public MyCounterModel() {}

    /** First competing increment. */
    @Actor(id = 0)
    public void first() {
        counter++;
    }

    /** Second competing increment. */
    @Actor(id = 1)
    public void second() {
        counter++;
    }

    /** Final check asserting neither increment was lost. */
    @Check
    public boolean preservesBothUpdates() {
        return counter == 2;
    }
}
