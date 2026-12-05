/** Finite JPF compiler/runtime compatibility probe; external verification only. */ public class PatternSwitchProbe {/**
 * Executes a non-preview String type-pattern switch; requires release21 or newer.
 * @param args unused launcher arguments
 */ public static void main(String[] args){Object x="hi";int result=switch(x){case String text->text.length();default->0;};if(result!=2)throw new AssertionError();}}
