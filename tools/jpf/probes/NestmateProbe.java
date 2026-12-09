/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class NestmateProbe {static class Nested{/**
 * Returns the private nestmate observation.
 * @return seven
 */ private static int read(){return 7;}}/**
 * Invokes a private nestmate helper and checks its returned observation.
 * @param args unused launcher arguments
 */ public static void main(String[] args){if(Nested.read()!=7)throw new AssertionError();}}
