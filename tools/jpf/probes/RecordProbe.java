/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class RecordProbe {record Item(int x){}/**
 * Exercises record construction and its generated toString bootstrap.
 * @param args unused launcher arguments
 */ public static void main(String[] args){Item x=new Item(7);if(!x.toString().equals("Item[x=7]"))throw new AssertionError();}}
