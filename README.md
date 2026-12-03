# A TreeSet per request: evidence

Scripts, raw results and patches behind the article *A TreeSet per request: the hidden regression in Spring Cloud Config 5.0.7* (Spanish: *Un TreeSet por request: la regresión escondida en Spring Cloud Config 5.0.7*).

Upstream: issue [spring-cloud/spring-cloud-config#3421](https://github.com/spring-cloud/spring-cloud-config/issues/3421) and pull request [#3422](https://github.com/spring-cloud/spring-cloud-config/pull/3422).

## What is here

| Folder | Article section | Contents |
|---|---|---|
| [`profiling/`](profiling) | Step 2 and step 3 | A/B profiling of 5.0.6 vs 5.0.7 on the preview pod of an Argo Rollouts blue/green deployment |
| [`k6/`](k6) | Fix 1 | The service with its JSON response cache off and on, measured with k6 |
| [`bench/`](bench) | Fix 2 | Plain Java test bench for `hasDottedKeys` and its variants, with an equivalence check |
| [`upstream/`](upstream) | Fix 2, steps 8 to 10 | The patches sent upstream, the JMH results with and without the change, and the test suite results |

### `profiling/`

- `run-profiling.sh`: one profiling run. It patches the Rollout's preview pod to the image being measured and adds `-XX:StartFlightRecording=delay=150s,duration=300s,settings=profile`. It starts 4 closed-loop `wget` workers from the active pod against the 15 routes, and reads `cpu.stat` of the container at the start and end of the JFR window. Then it copies the `.jfr` file back. The caller rolls the Rollout back afterwards.
- `result-5.0.6.txt`, `result-5.0.7.txt`: requests, CPU and CPU per request inside the 5 minute window. 4.44 ms vs 7.81 ms per request.
- `jfr-frames.md`: share of JFR execution samples whose stack contains each frame, for both versions. `frames.py` builds it from `jfr print --events jdk.ExecutionSample` output.

### `k6/`

- `load.js`: 4 virtual users with no pause, a random catalog per iteration, checks for status 200 and for the `X-Config-Cache: HIT` header.
- `run.sh`: starts the service jar locally with the cache TTL as argument (`0s` turns it off), runs 20 s of warm-up and 60 s measured with `--summary-export`, and reads process CPU with `ps`.
- `k6-sin-cache.*` (cache off) and `k6-con-cache.*` (cache on): k6 text and JSON summaries. `result-*.txt`: requests per second, CPU per request, latency and cache hits.

### `bench/`

- `DottedKeyBench.java`: the 5.0.7 methods copied verbatim (marked `UPSTREAM`) next to the variants we tried. It first checks that every variant returns the same result for 200,000 random key sets, then times them (warm-up, then best of 5 rounds with `System.nanoTime`).
- `Sweep.java`: sweeps 100, 2,000 and 20,000 keys at 3, 8 and 15 levels, in flat-catalog and Spring styles.
- `RealKeys.java`: runs the same comparison on key files, one key per line.

Run with any JDK 17+:

```
javac -d out bench/*.java && java -cp out DottedKeyBench && java -cp out Sweep
```

These are not JMH numbers. Read them as ratios.

### `upstream/`

- `0001-…patch`: the fix and its test (`Fixes gh-3421`).
- `0002-…patch`: the JMH benchmark `EnvironmentControllerBenchmarks`, in test scope.
- `jmh-without-change.txt`, `jmh-with-change.txt`: JMH on the same machine. Flat keys: 478 → 250 µs (2,000 keys) and 7,362 → 3,020 µs (20,000 keys). Dotted keys: unchanged.
- `test-suite-5.0.x.txt`, `test-suite-main.txt`: `spring-cloud-config-server` test suite with both patches, on `5.0.x` and on `main`.

## What changed from the original evidence

- Service, namespace, pod, image registry, route and local path names were replaced with generic ones. The catalog names follow the article: `shop.categories-*`, `shop.brands-*`, `shop.countries-*`. All numbers are unchanged.
- The raw JFR dumps are not published. Besides the frames in this study, they contain frames from internal libraries unrelated to it. `jfr-frames.md` is derived from them with `frames.py`.
- Comments in the scripts are in Spanish, as they were written.

## License

Apache License 2.0. The methods marked `UPSTREAM` in `bench/DottedKeyBench.java` and the code in the patches come from Spring Cloud Config, also under Apache License 2.0.
