/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class StringSwitchProbe {/**
 * Checks compiler-lowered String hash/equals switch dispatch.
 * @param args unused launcher arguments
 */ public static void main(String[] args){String s="right";int x=switch(s){case "left"->1;case "right"->2;default->3;};if(x!=2)throw new AssertionError();}}
