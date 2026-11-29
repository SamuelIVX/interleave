/** Saved seed159064102 case2: primitive builder writes and fresh String allocations affect sharing differently. */
@Model public class Fixture {
    public int value;
    public Fixture() {}
    @Actor(id=0) public void actor() {
        int x=-19;
        {StringBuilder b=new StringBuilder(0);b.append(x);x=b.toString().length();}
        {String s=String.valueOf(x);x=s.hashCode();}
        value=x;
    }
}
