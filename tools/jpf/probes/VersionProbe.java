/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class VersionProbe {/**
 * Executes a minimal arithmetic/branch class at the requested class-file version.
 * @param args unused launcher arguments
 */ public static void main(String[] args){int x=1;if(x!=1)throw new AssertionError();}}
