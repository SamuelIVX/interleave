/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class EnumProbe {enum Kind{A,B}/**
 * Initializes enum machinery and verifies declaration-order ordinals.
 * @param args unused launcher arguments
 */ public static void main(String[] args){if(Kind.B.ordinal()!=1)throw new AssertionError();}}
