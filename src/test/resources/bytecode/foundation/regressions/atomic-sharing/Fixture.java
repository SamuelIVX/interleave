// Saved seed 0x1002026/case5: primitive atomic writes must not trigger reference publication.
@Model public class Fixture {
    public int value;
    public Fixture() {}
    @Actor(id=0) public void actor() {
        int x=-15;
        {java.util.concurrent.atomic.AtomicInteger a=new java.util.concurrent.atomic.AtomicInteger(x);
            if(a.compareAndSet(x,6))x=a.get();a.set(x+1);x=a.get();}
        {java.util.concurrent.atomic.AtomicInteger a=new java.util.concurrent.atomic.AtomicInteger(x);
            if(a.compareAndSet(x,7))x=a.get();a.set(x+1);x=a.get();}
        value=x;
    }
}
