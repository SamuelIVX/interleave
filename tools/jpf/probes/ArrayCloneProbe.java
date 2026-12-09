/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class ArrayCloneProbe {/**
 * Checks that cloning produces independent array element storage.
 * @param args unused launcher arguments
 */ public static void main(String[] args){int[] x={7};int[] y=x.clone();y[0]=8;if(x[0]!=7||y[0]!=8)throw new AssertionError();}}
