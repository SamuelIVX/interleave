/** JPF-only thread adapter; excludes startup/join/printing from normalized actor outcomes. */
public class JpfMain {
    static class Actor0 extends Thread {
        final Fixture fixture;
        /** Binds the first fixed actor. @param f shared fixture */
        Actor0(Fixture f) { super("actor0"); fixture = f; }
        /** Invokes the corresponding shared actor body. */
        public void run() { fixture.first(); }
    }
    static class Actor1 extends Thread {
        final Fixture fixture;
        /** Binds the second fixed actor. @param f shared fixture */
        Actor1(Fixture f) { super("actor1"); fixture = f; }
        /** Invokes the corresponding shared actor body. */
        public void run() { fixture.second(); }
    }
    /**
     * Runs JPF-only thread startup, joins, and outcome projection, throwing on invalid final state.
     *
     * @param args unused arguments
     * @throws InterruptedException if joining an actor thread is interrupted
     * @throws AssertionError if {@link Fixture#valid()} returns {@code false}
     */
    public static void main(String[] args) throws InterruptedException {
        Fixture fixture = new Fixture();
        Thread first = new Actor0(fixture), second = new Actor1(fixture);
        first.start();
        second.start();
        first.join();
        second.join();
        System.out.println("NORMALIZED:FINAL:" + fixture.arr[0]);
        if (!fixture.valid()) throw new AssertionError("array-slot-race");
    }
}
