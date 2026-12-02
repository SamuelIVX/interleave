/** Finite library operations with local mutable helpers and immutable published results. */
package examples.bytecode;

import dev.samhb.interleave.bytecode.Actor;
import dev.samhb.interleave.bytecode.Check;
import dev.samhb.interleave.bytecode.Model;
import java.util.Objects;

/** Exercises selected descriptors without executing target code on the host JVM. */
@Model
public class CoreLibrary {
    /** Immutable actor result. */
    public String text;
    /** Cached box with a deterministic setup-owned identity. */
    public Integer number;
    /** Creates the shared fixture through interpreted setup. */
    public CoreLibrary() {}

    /** Clones a local array, builds local text and publishes immutable values. */
    @Actor(id=0)
    public void actor() {
        int[] original=new int[1];original[0]=Math.abs(-7);
        int[] copy=original.clone();original[0]=8;
        StringBuilder builder=new StringBuilder(4);builder.append("n=").append(copy[0]);
        text=builder.toString();number=Integer.valueOf(copy[0]);
    }

    /** Checks only pure library operations on immutable state.
     * @return whether cloning, building and boxing retained their specified values */
    @Check
    public boolean valid() {return Objects.nonNull(text) && text.equals("n=7") && number.intValue()==7;}
}
