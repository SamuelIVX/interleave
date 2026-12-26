/** JPF-only thread adapter; excludes startup/join/printing from normalized actor outcomes. */
public class JpfMain {
    static class Actor0 extends Thread {
        final Fixture fixture;
        Actor0(Fixture f) { super("actor0"); fixture = f; }
        public void run() { fixture.first(); }
    }
    static class Actor1 extends Thread {
        final Fixture fixture;
        Actor1(Fixture f) { super("actor1"); fixture = f; }
        public void run() { fixture.second(); }
    }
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
