/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class TwrProbe {static int count;static class Item implements AutoCloseable{/** Records one interpreted resource close. */ public void close(){count++;}}/**
 * Checks that both interpreted resources close normally.
 * @param args unused launcher arguments
 */ public static void main(String[] args){try(Item a=new Item();Item b=new Item()){}if(count!=2)throw new AssertionError();}}
