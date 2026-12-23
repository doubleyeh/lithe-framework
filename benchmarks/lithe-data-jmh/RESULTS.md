# LITHE Data JMH Benchmark Results

Raw data:

- Full run (Throughput / AverageTime / SampleTime): `benchmarks/lithe-data-jmh/results/jmh-results.json`
- Throughput + GC profiler run (`-prof gc`): `benchmarks/lithe-data-jmh/results/jmh-gc-results.json`
- Console logs: `benchmarks/lithe-data-jmh/results/jmh-run.log`, `benchmarks/lithe-data-jmh/results/jmh-gc-run.log`

## Environment

- Date: 2026-12-18 (local machine)
- JDK: Oracle JDK 21.0.10 (Java HotSpot 64-Bit Server VM 21.0.10+8-LTS-217), `-Xms512m`, `-Xmx512m`
- Maven: 3.9.6; JMH: 1.37
- MySQL: 8.4.9 on localhost:3306 (real server, no lock simulation)
- Machine: Intel Pentium G4560 @ 3.50 GHz, 2 cores / 4 logical processors, 16 GB RAM
- OS: Windows 10 IoT Enterprise LTSC (10.0.19044), amd64

## Workload parameters

- Scale parameter: `rows=1000` (1,000 owners / 2,000 children) and `rows=10000` (10,000 owners / 20,000 children) seeded through JDBC batch insert
- Connection handling: `LitheConnectionPool` (`PoolConfig.of(16)`) over the MySQL `MysqlDataSource`; `JdbcDataAccess` fetch size 64
- JDBC batch insert: 100 rows per invocation into `bench_batch` (auto-increment id)
- Batch relation fetch: 100 owners loaded per invocation, lazy children collection triggered once; ORM batches owner ids into one `IN` query
- Streaming: `SELECT id, name, email FROM bench_owners ORDER BY id LIMIT <rows>` consumed through `SqlOperations.stream` with JDBC fetch size 64
- Concurrent benchmarks: `@Threads(4)` over the shared pool for `concurrentJdbcQuery` and `concurrentOrmFind`
- JMH full run: class modes Throughput / AverageTime / SampleTime, 1 fork, 2 warmup iterations x 1 s, 3 measurement iterations x 1 s
- JMH GC run: `-bm thrpt -prof gc`, 1 fork, 2 warmup iterations x 1 s, 3 measurement iterations x 1 s

## Results: rows=1000

| Benchmark | Throughput (ops/s) | Avg latency (ms/op) | P95 latency (ms/op) | P99 latency (ms/op) | Alloc (B/op) | GC count (trial) | GC time (ms, trial) |
|---|---:|---:|---:|---:|---:|---:|---:|
| JDBC single query (RowMapper) | 965.06 | 0.7581 | 1.1633 | 1.7879 | 25,695.7 | 1 | 2 |
| JDBC batch insert (100 rows) | 181.22 | 7.2628 | 13.1277 | 28.0232 | 177,723.1 | 0 | 0 |
| DTO projection mapping (ORM query) | 1,235.16 | 0.8930 | 2.4732 | 3.7818 | 31,273.1 | 1 | 2 |
| ORM find (fresh context) | 1,090.00 | 0.8870 | 1.3373 | 2.1713 | 34,161.7 | 1 | 2 |
| Identity Map hit | 21,401,112.89 | 0.0000 | 0.0001 | 0.0002 | 112.0 | 23 | 19 |
| Dirty checking + single-row update flush | 252.70 | 4.5820 | 5.6869 | 11.4020 | 27,114.1 | 0 | 0 |
| ORM persist + flush (insert) | 264.86 | 3.6285 | 5.0192 | 6.5395 | 30,698.0 | 0 | 0 |
| Batch relation fetch (100 owners, 2 children each) | 148.89 | 5.6155 | 9.1341 | 12.8926 | 727,239.8 | 1 | 3 |
| Streaming read | 258.06 | 4.5471 | 5.3465 | 6.2170 | 721,571.5 | 2 | 4 |
| Concurrent JDBC query (4 threads) | 5,142.54 | 0.7732 | 1.3292 | 2.6296 | 24,816.5 | 7 | 15 |
| Concurrent ORM find (4 threads) | 5,110.69 | 1.0859 | 1.3906 | 3.1978 | 32,665.7 | 10 | 23 |

## Results: rows=10000

| Benchmark | Throughput (ops/s) | Avg latency (ms/op) | P95 latency (ms/op) | P99 latency (ms/op) | Alloc (B/op) | GC count (trial) | GC time (ms, trial) |
|---|---:|---:|---:|---:|---:|---:|---:|
| JDBC single query (RowMapper) | 1,204.24 | 0.7477 | 1.1995 | 1.9529 | 25,826.8 | 0 | 0 |
| JDBC batch insert (100 rows) | 168.17 | 7.1117 | 6.5901 | 11.5984 | 177,062.7 | 0 | 0 |
| DTO projection mapping (ORM query) | 1,216.36 | 0.8708 | 2.6853 | 4.8149 | 31,241.2 | 0 | 0 |
| ORM find (fresh context) | 1,059.81 | 0.9055 | 1.6404 | 2.4361 | 34,122.4 | 0 | 0 |
| Identity Map hit | 20,831,883.90 | 0.0001 | 0.0001 | 0.0002 | 112.0 | 22 | 20 |
| Dirty checking + single-row update flush | 146.09 | 3.6633 | 5.4755 | 16.8383 | 26,869.7 | 0 | 0 |
| ORM persist + flush (insert) | 267.33 | 3.5788 | 9.5650 | 17.1796 | 30,691.6 | 0 | 0 |
| Batch relation fetch (100 owners, 2 children each) | 194.99 | 5.1587 | 7.9135 | 9.6148 | 727,295.0 | 2 | 6 |
| Streaming read | 34.90 | 29.9091 | 28.3640 | 33.8159 | 7,100,437.7 | 3 | 7 |
| Concurrent JDBC query (4 threads) | 5,117.32 | 0.7933 | 1.3414 | 2.5395 | 25,017.4 | 1 | 4 |
| Concurrent ORM find (4 threads) | 5,211.43 | 0.8205 | 1.3558 | 3.0392 | 33,001.6 | 5 | 10 |

Notes:

- Throughput unit in JMH JSON is ops/ms; the table converts to ops/s by multiplying by 1000. Concurrent benchmark throughput is aggregate ops/s across the 4 threads.
- Average and P95/P99 columns come from JMH AverageTime and SampleTime results respectively; sample iterations were about 1 second each.
- Alloc is `gc.alloc.rate.norm` (bytes per operation); GC count/time are trial totals from the `-prof gc` run. `0` means below reporting precision.
- These are short local single-machine measurements, not production capacity guarantees. Differences between servers, storage, MySQL configuration, connection pooling, and JVM flags can materially change results.
