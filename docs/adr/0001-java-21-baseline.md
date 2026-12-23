# ADR 0001: Java 21 LTS Baseline

- Status: Accepted
- Context: LITHE requires stable virtual threads and a modern language baseline without Preview APIs.
- Decision: Compile and run on Java 21 LTS with release 21. Do not depend on Preview APIs such as ScopedValue.
- Alternatives considered: Java 17 (no stable virtual threads), Java 25 (exceeds minimum baseline).
- Consequences: All modules use the same compiler release and toolchain.
- Related modules: All modules.
