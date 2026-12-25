/** Run-owned membership for complete bytecode strategy products, with no exact approximate shadow. */
package dev.samhb.interleave.bytecode;

import dev.samhb.interleave.state.BitstateFilter;
import java.nio.ByteBuffer;
import java.util.*;

/** Selects exact canonical buckets or one Bloom filter; key ownership stays inside the explorer. */
final class BytecodeMembership {
    /** Exact payload buckets exist only for exact selection. */
    private final Map<Integer, List<byte[]>> exact;
    /** Logical filter capacity; zero selects exact membership. */
    private final int bits;
    /** Positive probe count for approximate membership, otherwise zero. */
    private final int hashes;
    /** The sole approximate filter, allocated only after its resource preflight. */
    private BitstateFilter filter;

    /** Validates a run-owned storage selection without allocating the selected filter yet.
     * @param bits logical bit budget, or zero for exact
     * @param hashes positive probe count, or zero for exact
     * @throws IllegalArgumentException for inconsistent/nonpositive selections */
    BytecodeMembership(int bits, int hashes) {
        if (bits < 0 || hashes < 0 || (bits == 0) != (hashes == 0))
            throw new IllegalArgumentException("Invalid bytecode storage selection");
        this.bits = bits;
        this.hashes = hashes;
        exact = bits == 0 ? new HashMap<>() : null;
    }

    /** Computes fixed filter backing bytes including word rounding, excluding JVM overhead.
     * @return zero for exact, otherwise the one filter's backing payload */
    long filterBytes() {
        return ((bits + 63L) / 64) * 8;
    }

    /** Preflights fixed backing plus one temporary probe-index array before either can allocate.
     * @return membership payload demand; excludes JVM headers and the rest of the checker */
    long requiredBytes() {
        return filterBytes() + 4L * hashes;
    }

    /** Releases the prior approximate filter before preflight; exact buckets reset in clear. */
    void discardFilter() {
        filter = null;
    }

    /** Starts an empty traversal after the explorer has preflighted its membership budget. */
    void clear() {
        if (exact != null) exact.clear();
        else if (filter == null) filter = new BitstateFilter(bits, hashes);
        else filter.clear();
    }

    /** Preserves legacy exact key budgets while domain-separating the approximate product universe.
     * Each exact run/iteration already owns a distinct map and immutable strategy/bound.
     * @param canonical full model bytes
     * @param bound selected CBS bound
     * @param lastActor previous actor
     * @param cost consumed preemptions
     * @param sleepMask selected DPOR continuation subset
     * @return the owned selection's complete membership key */
    byte[] encode(byte[] canonical, Integer bound, int lastActor, int cost, Integer sleepMask) {
        return encode(canonical, bound, lastActor, cost, sleepMask, approximate());
    }

    /** Writes the current filter domain or the historical isolated exact-map layout.
     * @param canonical full model state
     * @param bound immutable CBS bound
     * @param lastActor previous actor
     * @param cost consumed preemptions
     * @param sleepMask complete unchanged continuation subset
     * @param domain include explicit run-domain tag and CBS bound
     * @return owned bytes; public snapshot digests always use canonical bytes alone */
    private static byte[] encode(
            byte[] canonical, Integer bound, int lastActor, int cost, Integer sleepMask, boolean domain) {
        if (bound != null && sleepMask != null) throw new IllegalArgumentException("Mixed bytecode strategy product");
        if (!domain && bound == null && sleepMask == null) return canonical;
        int extra = bound != null ? domain ? 12 : 8 : sleepMask != null ? 4 : 0;
        var bytes = ByteBuffer.allocate(canonical.length + (domain ? 1 : 0) + extra);
        if (domain) bytes.put((byte) (bound != null ? 1 : sleepMask != null ? 2 : 0));
        bytes.put(canonical);
        if (bound != null) {
            if (domain) bytes.putInt(bound);
            bytes.putInt(lastActor).putInt(cost);
        }
        if (sleepMask != null) bytes.putInt(sleepMask);
        return bytes.array();
    }

    /** Tests full byte equality for exact storage, or all probes for the sole filter.
     * @param key complete strategy product
     * @return membership; approximate positives may suppress unseen states */
    boolean contains(byte[] key) {
        int hash = Arrays.hashCode(key);
        if (exact == null) return filter.contains(hash);
        var bucket = exact.get(hash);
        return bucket != null && bucket.stream().anyMatch(previous -> Arrays.equals(previous, key));
    }

    /** Retains one owned exact key or marks its probes, never both.
     * @param key newly admitted owned strategy product */
    void add(byte[] key) {
        int hash = Arrays.hashCode(key);
        if (exact == null) filter.mark(hash);
        else exact.computeIfAbsent(hash, ignored -> new ArrayList<>()).add(key);
    }

    /** Reports whether this storage discards canonical payloads after hashing.
     * @return true for one-filter membership */
    boolean approximate() {
        return exact == null;
    }

    /** Counts actual occupied logical bits without counting duplicate insertions as coverage.
     * @return zero for exact/unallocated storage, otherwise occupied bits */
    int occupiedBits() {
        return filter == null ? 0 : filter.bitCount();
    }
}
