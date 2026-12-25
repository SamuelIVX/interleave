/** Public admission contracts for monitor ownership and exception control flow. */
package dev.samhb.interleave.bytecode;

import static dev.samhb.interleave.format.BytecodeProgramLoader.load;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.classfile.*;
import java.lang.classfile.instruction.SwitchCase;
import java.nio.file.*;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BytecodeMonitorVerificationTest {
    /** A straight-line critical section with no throwing body needs no handler.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nonThrowingBodyNeedsNoCleanup(@TempDir Path directory) throws Exception {
        var classes = actor(
                directory,
                code -> code.aload(0)
                        .dup()
                        .astore(1)
                        .monitorenter()
                        .nop()
                        .aload(1)
                        .monitorexit()
                        .return_());
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A held lock must be released even when the actor contains no exception table.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void returnCannotLeaveALockHeld(@TempDir Path directory) throws Exception {
        reject(
                actor(directory, c -> c.aload(0).dup().astore(1).monitorenter().return_()),
                "MALFORMED",
                "Return with unmatched monitor entry",
                4);
    }

    /** A standalone exit must not be skipped by the monitor-free fast path.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void exitRequiresAMatchingEntry(@TempDir Path directory) throws Exception {
        reject(actor(directory, c -> c.aload(0).monitorexit().return_()), "MALFORMED", "Unbalanced monitor exit", 1);
    }

    /** An entry must save the duplicated reference used to release the lock.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void entryRequiresASavedLock(@TempDir Path directory) throws Exception {
        reject(
                actor(directory, c -> c.aload(0).monitorenter().return_()),
                "UNSUPPORTED",
                "Monitor entry needs compiler lock-slot wiring",
                1);
    }

    /** Division in a critical section can escape before the normal exit.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void throwingBodyRequiresCleanup(@TempDir Path directory) throws Exception {
        reject(
                actor(
                        directory,
                        c -> c.aload(0)
                                .dup()
                                .astore(1)
                                .monitorenter()
                                .iconst_1()
                                .iconst_0()
                                .idiv()
                                .pop()
                                .aload(1)
                                .monitorexit()
                                .return_()),
                "MALFORMED",
                "Missing exceptional monitor cleanup",
                6);
    }

    /** A local write may not replace the saved reference or overlap it with a wide value.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void activeLockSlotCannotBeOverwritten(@TempDir Path directory) throws Exception {
        for (var kind : List.of(TypeKind.REFERENCE, TypeKind.LONG, TypeKind.DOUBLE)) {
            var classes = actor(directory.resolve(kind.name()), c -> {
                c.aload(0).dup().astore(2).monitorenter();
                switch (kind) {
                    case REFERENCE -> c.aconst_null().astore(2);
                    case LONG -> c.lconst_0().lstore(1);
                    case DOUBLE -> c.dconst_0().dstore(1);
                    default -> throw new AssertionError(kind);
                }
                c.return_();
            });
            reject(classes, "MALFORMED", "Active monitor slot overwritten", 5);
        }
    }

    /** Equal operand stacks at a join cannot conceal inconsistent monitor histories.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void branchJoinRequiresIdenticalLocks(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var join = c.newLabel();
            c.iconst_0()
                    .ifeq(join)
                    .aload(0)
                    .dup()
                    .astore(1)
                    .monitorenter()
                    .labelBinding(join)
                    .return_();
        });
        reject(classes, "MALFORMED", "Inconsistent monitor stacks", 8);
    }

    /** A branch cannot bypass the DUP immediately before the saved lock store.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void branchCannotBypassLockDuplication(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var store = c.newLabel();
            c.aload(0)
                    .dup()
                    .iconst_0()
                    .ifeq(store)
                    .pop()
                    .dup()
                    .labelBinding(store)
                    .astore(1)
                    .monitorenter()
                    .aload(1)
                    .monitorexit()
                    .return_();
        });
        reject(classes, "UNSUPPORTED", "Branch bypasses compiler monitor wiring", 8);
    }

    /** A branch cannot supply its own reference to an otherwise valid exit.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void branchCannotBypassLockReload(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var exit = c.newLabel();
            c.aload(0)
                    .dup()
                    .astore(1)
                    .monitorenter()
                    .aload(1)
                    .iconst_0()
                    .ifeq(exit)
                    .pop()
                    .aload(1)
                    .labelBinding(exit)
                    .monitorexit()
                    .return_();
        });
        reject(classes, "UNSUPPORTED", "Branch bypasses compiler monitor wiring", 11);
    }

    /** Ordinary branches cannot enter a handler even with a compatible stack.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void handlerRejectsNormalEntry(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var start = c.newLabel();
            var handler = c.newLabel();
            c.iconst_0()
                    .ifeq(start)
                    .aconst_null()
                    .goto_(handler)
                    .labelBinding(start)
                    .aconst_null()
                    .athrow()
                    .labelBinding(handler)
                    .pop()
                    .return_()
                    .exceptionCatchAll(start, handler, handler);
        });
        reject(classes, "UNSUPPORTED", "Cleanup cannot have normal control-flow entry", 10);
    }

    /** The start of a nonthrowing region must still seed its cleanup obligations.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void nonThrowingRegionStillChecksItsHandler(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var start = c.newLabel();
            var end = c.newLabel();
            var handler = c.newLabel();
            c.nop()
                    .labelBinding(start)
                    .nop()
                    .labelBinding(end)
                    .return_()
                    .labelBinding(handler)
                    .pop()
                    .aload(0)
                    .monitorexit()
                    .return_()
                    .exceptionCatchAll(start, end, handler);
        });
        reject(classes, "MALFORMED", "Unbalanced monitor exit", 5);
    }

    /** An empty protected region fails at the handler location before operand verification.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void emptyHandlerRangeIsInvalid(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var start = c.newLabel();
            var handler = c.newLabel();
            c.nop()
                    .labelBinding(start)
                    .return_()
                    .labelBinding(handler)
                    .athrow()
                    .exceptionCatchAll(start, start, handler);
        });
        reject(classes, "MALFORMED", "Invalid exception handler bounds", 2);
    }

    /** The exclusive end may be the code length. A wide jump has no fallthrough into cleanup.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void protectedRangeMayEndAfterLastInstruction(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var start = c.newLabel();
            var handler = c.newLabel();
            var end = c.newLabel();
            c.aconst_null()
                    .goto_w(start)
                    .labelBinding(handler)
                    .athrow()
                    .labelBinding(start)
                    .athrow()
                    .labelBinding(end)
                    .exceptionCatchAll(start, end, handler);
        });
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Check every switch edge, including the arm not taken for the constant selector.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void tableSwitchChecksBothArms(@TempDir Path directory) throws Exception {
        for (boolean badDefault : new boolean[] {true, false}) {
            var classes = actor(directory.resolve(Boolean.toString(badDefault)), c -> {
                var bad = c.newLabel();
                var good = c.newLabel();
                c.iconst_0()
                        .tableswitch(0, 0, badDefault ? bad : good, List.of(SwitchCase.of(0, badDefault ? good : bad)))
                        .labelBinding(good)
                        .return_()
                        .labelBinding(bad)
                        .aload(0)
                        .monitorexit()
                        .return_();
            });
            reject(classes, "MALFORMED", "Unbalanced monitor exit", 22);
        }
    }

    /** A handler cannot accept both an unlocked throw and a throw while holding a lock.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void laterThrowChecksHandlerLockHistory(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var start = c.newLabel();
            var handler = c.newLabel();
            c.labelBinding(start)
                    .aload(0)
                    .dup()
                    .astore(1)
                    .monitorenter()
                    .aconst_null()
                    .athrow()
                    .labelBinding(handler)
                    .athrow()
                    .exceptionCatchAll(start, handler, handler);
        });
        reject(classes, "MALFORMED", "Inconsistent monitor stacks", 6);
    }

    /** A typed Throwable cleanup covers every modeled exception and releases the saved lock.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void throwableCleanupCoversAllFaults(@TempDir Path directory) throws Exception {
        var classes = actor(directory, c -> {
            var start = c.newLabel();
            var handler = c.newLabel();
            c.aload(0)
                    .dup()
                    .astore(1)
                    .monitorenter()
                    .labelBinding(start)
                    .aconst_null()
                    .athrow()
                    .labelBinding(handler)
                    .astore(2)
                    .aload(1)
                    .monitorexit()
                    .aload(2)
                    .athrow()
                    .exceptionCatch(start, handler, handler, java.lang.constant.ClassDesc.of("java.lang.Throwable"));
        });
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** Incrementing another local leaves a monitor saved in slot zero intact.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void independentIncrementPreservesSavedLock(@TempDir Path directory) throws Exception {
        var classes = actor(
                directory,
                c -> c.iconst_0()
                        .istore(1)
                        .aload(0)
                        .dup()
                        .astore(0)
                        .monitorenter()
                        .iinc(1, 1)
                        .aload(0)
                        .monitorexit()
                        .return_());
        assertDoesNotThrow(() -> load(classes, "Fixture"));
    }

    /** A reachable class literal is outside the supported constant profile.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void unsupportedConstantKeepsItsPosition(@TempDir Path directory) throws Exception {
        reject(
                actor(
                        directory,
                        c -> c.nop()
                                .ldc(java.lang.constant.ConstantDescs.CD_Object)
                                .pop()
                                .return_()),
                "UNSUPPORTED",
                "Unsupported reachable opcode LDC",
                1);
    }

    /** A final nonterminal instruction cannot fall through past the end of Code.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void fallthroughRequiresAnInstruction(@TempDir Path directory) throws Exception {
        reject(actor(directory, c -> c.nop().nop()), "MALFORMED", "Invalid instruction target", 1);
    }

    /** An observer write is rejected at the actual field update, not at method entry.
     * @param directory compiler workspace
     * @throws Exception for fixture failures */
    @Test
    void checkWriteKeepsItsPosition(@TempDir Path directory) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              static int value;
              public Fixture(){}
              @Actor(id=0) public void actor(){}
              @Check public boolean valid(){value=1;return true;}
            }
            """);
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals("PURITY", error.category(), error.getMessage());
        assertEquals(new BytecodeLocation("Fixture", "valid", "()Z", 1), error.location());
    }

    /** Replaces only the actor body, retaining its annotation and the real fixture constructor.
     * @param directory compiler workspace
     * @param body instructions and exception table
     * @return class root for public loading
     * @throws Exception for fixture failures */
    private static Path actor(Path directory, Consumer<CodeBuilder> body) throws Exception {
        var classes = BytecodeFixtures.compile(directory, 26, """
            @Model public class Fixture {
              public Fixture(){}
              @Actor(id=0) public void actor(){}
            }
            """);
        var api = ClassFile.of();
        var file = classes.resolve("Fixture.class");
        Files.write(file, api.transformClass(api.parse(file), (out, item) -> {
            if (item instanceof MethodModel method && method.methodName().equalsString("actor"))
                out.transformMethod(method, (builder, element) -> {
                    if (element instanceof CodeModel) builder.withCode(body);
                    else builder.with(element);
                });
            else out.with(item);
        }));
        return classes;
    }

    /** Checks the failing instruction as well as the reason for rejection.
     * @param classes fixture class root
     * @param category diagnostic family
     * @param reason distinguishing explanation
     * @param bci expected actor instruction offset */
    private static void reject(Path classes, String category, String reason, int bci) {
        var error = assertThrows(BytecodeLoadException.class, () -> load(classes, "Fixture"));
        assertEquals(category, error.category(), error.getMessage());
        assertTrue(error.getMessage().contains(reason), error.getMessage());
        assertEquals(new BytecodeLocation("Fixture", "actor", "()V", bci), error.location());
    }
}
