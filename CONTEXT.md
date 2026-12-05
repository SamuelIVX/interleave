<!-- Interleave domain vocabulary; behavior and implementation decisions belong in specifications. -->
# Interleave

Vocabulary for explicit-state checking across existing models and the selected bytecode profile.

## Language

**Actor**: A fixed modeled participant whose actions the checker schedules. In the bytecode profile an actor is an annotation-declared method invocation on the shared fixture.

**Scheduling transition**: One selected actor's observable operation and any justified local computation around that operation. It is distinct from an executed opcode.
_Avoid_: instruction when referring to a scheduler choice.

**Instruction fuel**: The remaining allowance for interpreted opcodes in one actor's execution, setup, or one check invocation.
_Avoid_: transition limit.

**Cutoff**: An omitted modeled operation that ends one bounded execution prefix. It does not freeze the actor for continued execution of that prefix.

**Budget owner**: The setup, actor or observer allowance charged by an operation. It can differ from the executing actor when an escaped Throwable grows its suppression payload.

**Intrinsic continuation**: Frozen interpreted arguments and work retained between a trusted operation’s receiver-monitor entry, body and exit.

**Resource interruption**: An external checker stop, such as a deadline or global memory safeguard. It establishes incompleteness without asserting a reproducible modeled cutoff.

**Sharedness history**: Irreversible knowledge that an object has become shared during an execution, even if its current references later change.

**Bytecode location**: An artifact-bound class, method descriptor and bytecode index, optionally accompanied by a compiler line number.
_Avoid_: source span for bytecode evidence.

**Mutation population**: The selected production classes and mutation operators whose actual mutant identities form one census. Its denominator is distinct from another population's denominator.

**Analysis protocol**: The toolchain, eligible tests, operators, harness policy and execution settings under which mutation outcomes are observed. Source and runtime inputs identify the particular revision analyzed under that protocol.

**Acceptance aggregate**: A complete validated mutation population for one immutable revision and one consistent set of production, test and runtime inputs. It may combine disjoint execution assignments; focused feedback under changed inputs is a separate observation.

**Preemption**: A scheduling change away from a still-enabled prior actor. Blocking or termination forces a zero-cost switch; a pending terminal event remains enabled until selected. CBS retains last actor and exact cost alongside canonical model state.

**Strategy product**: A modeled state together with search context that can affect future traversal, such as CBS's prior actor/cost or DPOR's sleeping continuations.

**Bitstate membership**: Approximate lookup through Bloom probes. A positive can suppress an unseen strategy product and miss behavior; it does not invent a concrete execution witness.
