/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class AssertionProbe {/**
 * Runs the expected failing assertion with assertions enabled by the JPF harness.
 * @param args unused launcher arguments
 */ public static void main(String[] args){assert false:"expected-probe-assertion";}}
