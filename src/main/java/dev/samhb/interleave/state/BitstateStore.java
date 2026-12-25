/** Approximate state store using a Bloom filter (bit-vector with k hash functions). Trades completeness for memory: may return false positives (claims a state was visited when it wasn't) but never false negatives. When a false positive occurs, the explorer skips a reachable state, potentially missing violations. Use {@link HashingStateStore} when exact results are required. */
package dev.samhb.interleave.state;

import dev.samhb.interleave.core.Configuration;
import dev.samhb.interleave.search.ApproximateStateStore;
import dev.samhb.interleave.search.StateStore;
import java.util.Arrays;

/**
 * Approximate state store using a Bloom filter (bit-vector with k hash functions).
 * Trades completeness for memory: may return false positives (claims a state was
 * visited when it wasn't) but never false negatives. When a false positive occurs,
 * the explorer skips a reachable state, potentially missing violations.
 * Use {@link HashingStateStore} when exact results are required.
 *
 * <p>Default configuration uses a 1,000,003-bit array (~125 KB) with k=4 hash functions,
 * which keeps the false-positive rate negligible for the built-in benchmark corpus
 * (~46 states max). For larger programs, increase the bit-array size or reduce k.
 *
 * @see <a href="https://en.wikipedia.org/wiki/Bloom_filter">Bloom filter</a>
 */
public final class BitstateStore implements ApproximateStateStore {
    /** Encoder. */
    private final CanonicalEncoder encoder;
    /** Bitset. */
    private final BitstateFilter bitset;
    /** Size. */
    private final int size;
    /** Num hash functions. */
    private final int numHashFunctions;
    /** States marked. */
    private int statesMarked;
    /** Preemption bitsets. */
    private final BitstateFilter[] preemptionBitsets;
    /** Max preemptions. */
    private final int maxPreemptions;
    /** Preemption states marked. */
    private int preemptionStatesMarked;

    /**
     * Creates a bitstate store with the default of 4 hash functions.
     *
     * @param size the bit-array size (number of bits)
     * @throws IllegalArgumentException if size is not positive
     */
    public BitstateStore(int size) {
        this(size, 4);
    }

    /**
     * Creates a bitstate store with a custom bit-array size and number of hash functions.
     * Preemption capacity defaults to 2, which is enough for a context-bounded search at K=2.
     *
     * @param size the bit-array size (number of bits); must be positive
     * @param numHashFunctions the number of hash functions (k); must be positive
     * @throws IllegalArgumentException if size or numHashFunctions is not positive
     */
    public BitstateStore(int size, int numHashFunctions) {
        this(size, numHashFunctions, 2);
    }

    /**
     * Creates a bitstate store that can also represent preemption counts for context-bounded
     * search. One bit-vector is allocated per preemption count from 0 to {@code maxPreemptions}
     * inclusive, so memory grows linearly with the bound.
     *
     * <p>The capacity is a hard limit, not a hint. A context-bounded search asking for a bound
     * above this value cannot be represented, and the explorer rejects that rather than silently
     * weakening the search.
     *
     * @param size the bit-array size (number of bits) per preemption level; must be positive
     * @param numHashFunctions the number of hash functions (k); must be positive
     * @param maxPreemptions the highest preemption count this store can represent; must not be negative
     * @throws IllegalArgumentException if any argument is out of range
     */
    public BitstateStore(int size, int numHashFunctions, int maxPreemptions) {
        if (size <= 0) {
            throw new IllegalArgumentException("size must be positive");
        }
        if (numHashFunctions <= 0) {
            throw new IllegalArgumentException("numHashFunctions must be positive");
        }
        if (maxPreemptions < 0) {
            throw new IllegalArgumentException("maxPreemptions must not be negative");
        }
        this.encoder = new CanonicalEncoder();
        this.size = size;
        this.numHashFunctions = numHashFunctions;
        this.maxPreemptions = maxPreemptions;
        this.bitset = new BitstateFilter(size, numHashFunctions);
        this.statesMarked = 0;
        // Allocated lazily. A store used only for DFS/POR/DPOR never touches these, and eagerly
        // allocating maxPreemptions+1 full bit-vectors would add a few hundred KB per store for
        // every existing caller that never runs a context-bounded search.
        this.preemptionBitsets = new BitstateFilter[maxPreemptions + 1];
        this.preemptionStatesMarked = 0;
    }

    /**
     * Tests whether every Bloom probe bit for this canonical position is set.
     * @param config position whose canonical value is hashed
     * @return false for a definitely unseen position; true may be a false positive
     */
    @Override
    public boolean isVisited(Configuration config) {
        return bitset.contains(hashCode(config));
    }

    /** {@inheritDoc} */
    @Override
    public void markVisited(Configuration config) {
        bitset.mark(hashCode(config));
        statesMarked++;
    }

    /** {@inheritDoc} */
    @Override
    public void clear() {
        bitset.clear();
        statesMarked = 0;
        Arrays.fill(preemptionBitsets, null);
        preemptionStatesMarked = 0;
    }

    /**
     * Tests Bloom vectors at costs no greater than the current preemption cost.
     * @param config position whose canonical value is hashed
     * @param lastThreadId previous scheduled thread, included in the search identity
     * @param preemptions current cost within this store’s configured capacity
     * @return false if definitely unseen; true may be a Bloom false positive
     * @throws IllegalArgumentException if the cost lies outside the configured capacity
     */
    @Override
    public boolean isVisited(Configuration config, int lastThreadId, int preemptions) {
        requirePreemptionInRange(preemptions);
        int hash = 31 * hashCode(config) + lastThreadId;
        int[] indices = bitset.indices(hash);
        // Visited at budget p iff some recorded level q satisfies q <= p -- the same rule
        // HashingStateStore implements with a stored minimum. A state first reached using fewer
        // preemptions was explored with more budget remaining, so it subsumes this search and
        // re-exploring it would be wasted work.
        //
        // Checking only level p would be merely wasteful, but it would also make the two stores
        // answer this one method differently, so a search's behaviour would depend on which store
        // the caller happened to pass.
        for (int level = 0; level <= preemptions; level++) {
            BitstateFilter target = preemptionBitsets[level];
            if (target == null) {
                continue; // never marked at this level
            }
            if (target.containsIndices(indices)) {
                return true;
            }
        }
        return false;
    }

    /** {@inheritDoc} */
    @Override
    public void markVisited(Configuration config, int lastThreadId, int preemptions) {
        BitstateFilter target = preemptionBitset(preemptions);
        target.mark(31 * hashCode(config) + lastThreadId);
        preemptionStatesMarked++;
    }

    /**
     * Rejects preemption costs outside this store’s supported range.
     * @param preemptions preemption cost at this position
     */
    private void requirePreemptionInRange(int preemptions) {
        if (preemptions < 0 || preemptions > maxPreemptions) {
            throw new IllegalArgumentException(
                    "preemption count " + preemptions + " is outside this store's capacity [0, " + maxPreemptions
                            + "]; construct the store as new BitstateStore(size, k, maxPreemptions)");
        }
    }

    /**
     * Obtains the lazily allocated Bloom vector for this preemption cost.
     * @param preemptions preemption cost at this position
     * @return allocated Bloom vector for this cost; allocating it mutates store bookkeeping
     */
    private BitstateFilter preemptionBitset(int preemptions) {
        requirePreemptionInRange(preemptions);
        BitstateFilter existing = preemptionBitsets[preemptions];
        if (existing == null) {
            existing = new BitstateFilter(size, numHashFunctions);
            preemptionBitsets[preemptions] = existing;
        }
        return existing;
    }

    /**
     * Returns the highest preemption count this store can represent.
     *
     * @return the configured preemption capacity
     */
    public int maxPreemptions() {
        return maxPreemptions;
    }

    /**
     * Returns the number of states marked through the preemption-aware API.
     *
     * @return the count of preemption-aware marks
     */
    public int preemptionStatesMarked() {
        return preemptionStatesMarked;
    }

    /**
     * Returns the bit-array size.
     *
     * @return configured Bloom-filter bit-array capacity in bits
     */
    public int size() {
        return size;
    }

    /**
     * Returns the number of hash functions (k) used.
     *
     * @return the number of hash functions
     */
    public int numHashFunctions() {
        return numHashFunctions;
    }

    /**
     * Returns the number of distinct configurations marked as visited.
     *
     * @return the count of states passed to {@link #markVisited}
     */
    public int statesMarked() {
        return statesMarked;
    }

    /**
     * Returns the number of bits set across every bit vector this store owns.
     *
     * <p>A context-bounded search marks only in the per-preemption vectors, never in the main one.
     * Counting just the main vector would report zero for those runs, which is the same fabricated
     * "no false positives" claim as an empty store. Vectors are allocated lazily, so a store used
     * only for DFS/POR/DPOR still reports exactly what it did before.
     *
     * @return total bit cardinality
     */
    public int bitCount() {
        int total = bitset.bitCount();
        for (BitstateFilter preemptionBitset : preemptionBitsets) {
            if (preemptionBitset != null) {
                total += preemptionBitset.bitCount();
            }
        }
        return total;
    }

    /**
     * Returns the fraction of bits set across every vector this store actually wrote to.
     *
     * <p>The denominator counts only vectors in use. A context-bounded run marks exclusively in
     * the per-preemption vectors and never in the main one, so counting the main vector regardless
     * would understate density by the ratio of allocated to used vectors -- a K=0 bounded run
     * would report exactly half its true density.
     *
     * @return bit density in [0, 1]
     */
    public double bitDensity() {
        int vectors = vectorsInUse();
        if (vectors == 0) return 0.0;
        return (double) bitCount() / ((double) size * vectors);
    }

    /**
     * Counts the bit vectors that hold at least one mark, so capacity metrics divide by the
     * capacity actually consumed rather than the capacity allocated.
     *
     * <p>The main vector counts only when {@link #statesMarked()} is non-zero; a store used purely
     * for context-bounded search allocates it but never marks it.
     *
     * @return number of vectors in use
     */
    private int vectorsInUse() {
        return (statesMarked > 0 ? 1 : 0) + allocatedPreemptionVectors();
    }

    /**
     * Returns the number of preemption-specific Bloom vectors allocated so far.
     * @return number of non-null preemption-specific Bloom vectors
     */
    private int allocatedPreemptionVectors() {
        int count = 0;
        for (BitstateFilter preemptionBitset : preemptionBitsets) {
            if (preemptionBitset != null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Estimates the false-positive rate using the standard Bloom filter formula:
     * {@code (1 - e^(-k * n / m))^k} where {@code m} is the total capacity of the vectors in use,
     * {@code n} is the total number of marks, and {@code k = numHashFunctions}.
     *
     * <p>Counts are aggregated across all owned vectors, since a context-bounded run marks into
     * several of them. {@code m} is sized by {@link #vectorsInUse()} rather than by the allocated
     * vector count, so a run that never touches the main vector is not charged for it; charging
     * for it would halve the modelled load factor and understate the estimated false-positive rate.
     *
     * @return estimated false-positive probability in [0, 1]
     */
    public double estimatedFalsePositiveRate() {
        long n = (long) statesMarked + preemptionStatesMarked;
        if (n == 0) {
            return 0.0;
        }
        double m = (double) size * vectorsInUse();
        double k = numHashFunctions;
        double prob = 1.0 - Math.exp(-k * n / m);
        return Math.pow(prob, k);
    }

    /** {@inheritDoc} */
    @Override
    public StateStore freshCopy() {
        // Capacity must carry over. A copy that silently reset maxPreemptions to the 2-argument
        // default would under-report states explored for K > 2 and then trip the explorer's
        // capacity assertion.
        return new BitstateStore(size, numHashFunctions, maxPreemptions);
    }

    /**
     * Computes a 32-bit hash for a configuration from its canonical state encoding
     * and program counters.
     *
     * @param config the configuration to hash
     * @return a 32-bit hash code
     */
    private int hashCode(Configuration config) {
        int result = encoder.hashCode(config.state());
        result = 31 * result + config.programCounters().hashCode();
        return result;
    }
}
