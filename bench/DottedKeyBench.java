import java.util.*;

/**
 * Benchmark and equivalence check for the dotted-key gate in Spring Cloud Config's
 * EnvironmentController (5.0.7, commit 6ae36707). The methods marked UPSTREAM are copied
 * verbatim from that commit (Apache License 2.0).
 */
public class DottedKeyBench {

	record DottedKey(int start, int end) {
		static final DottedKey NONE = new DottedKey(-1, -1);
	}

	// ---- UPSTREAM (verbatim) ------------------------------------------------------------
	static boolean hasDottedKeys(Set<String> keys, Set<String> arrayContainers) {
		TreeSet<String> sorted = new TreeSet<>(keys);
		for (String key : sorted) {
			String next = sorted.higher(key);
			if (next != null && next.startsWith(key)) {
				return true;
			}
		}
		for (String container : arrayContainers) {
			String next = sorted.ceiling(container + ".");
			if (next != null && next.startsWith(container + ".")) {
				return true;
			}
		}
		return false;
	}

	static DottedKey dottedKey(String key, Set<String> keys, Set<String> arrayContainers) {
		int start = -1;
		int end = -1;
		for (int i = 1; i < key.length(); i++) {
			char delimiter = key.charAt(i);
			if (delimiter != '.' && delimiter != '[') {
				continue;
			}
			String prefix = key.substring(0, i);
			if (!keys.contains(prefix) && !(delimiter == '.' && arrayContainers.contains(prefix))) {
				continue;
			}
			if (start >= 0) {
				return new DottedKey(start, key.length());
			}
			start = key.lastIndexOf('.', i - 1) + 1;
			if (delimiter == '.' && key.charAt(i - 1) == ']') {
				end = i;
				continue;
			}
			return new DottedKey(start, key.length());
		}
		return (start >= 0) ? new DottedKey(start, end) : DottedKey.NONE;
	}

	static Set<String> arrayContainers(Set<String> keys) {
		Set<String> containers = new HashSet<>();
		for (String key : keys) {
			for (int open = key.indexOf('['); open >= 0; open = key.indexOf('[', open + 1)) {
				int close = key.indexOf(']', open);
				if (close > open + 1 && key.substring(open + 1, close).chars().allMatch(Character::isDigit)) {
					containers.add(key.substring(0, open));
				}
			}
		}
		return containers;
	}
	// ---- end UPSTREAM -------------------------------------------------------------------

	/** V1: exact gate. True iff some key has a delimiter-ended prefix that dottedKey reacts to. */
	static boolean hasDottedKeysExact(Set<String> keys, Set<String> arrayContainers) {
		for (String key : keys) {
			for (int i = 1; i < key.length(); i++) {
				char delimiter = key.charAt(i);
				if (delimiter != '.' && delimiter != '[') {
					continue;
				}
				String prefix = key.substring(0, i);
				if (keys.contains(prefix) || (delimiter == '.' && arrayContainers.contains(prefix))) {
					return true;
				}
			}
		}
		return false;
	}

	/** The per-request work of convertToMap that differs between variants. */
	static List<DottedKey> current(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = hasDottedKeys(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}

	static List<DottedKey> v1ExactGate(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = hasDottedKeysExact(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}

	static List<DottedKey> v2NoGate(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(dottedKey(k, keys, ac));
		return out;
	}


	/**
	 * V3: exact gate without allocations. The hash of each delimiter-ended prefix is built
	 * while scanning (same formula as String.hashCode), and only a hash hit pays for
	 * substring + contains.
	 */
	static boolean hasDottedKeysHashed(Set<String> keys, Set<String> arrayContainers) {
		int[] hashes = new int[keys.size() + arrayContainers.size()];
		int n = 0;
		for (String k : keys) hashes[n++] = k.hashCode();
		for (String c : arrayContainers) hashes[n++] = c.hashCode();
		Arrays.sort(hashes);
		for (String key : keys) {
			int h = 0;
			for (int i = 0; i < key.length(); i++) {
				char ch = key.charAt(i);
				if (i > 0 && (ch == '.' || ch == '[') && Arrays.binarySearch(hashes, h) >= 0) {
					String prefix = key.substring(0, i);
					if (keys.contains(prefix) || (ch == '.' && arrayContainers.contains(prefix))) {
						return true;
					}
				}
				h = 31 * h + ch;
			}
		}
		return false;
	}

	static List<DottedKey> v3HashedGate(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = hasDottedKeysHashed(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}

	static List<DottedKey> onlyArrayContainers(Set<String> keys) { arrayContainers(keys); return List.of(); }
	static List<DottedKey> onlyGateNow(Set<String> keys) { hasDottedKeys(keys, arrayContainers(keys)); return List.of(); }


	/** V6: sorted array instead of TreeSet, and exact: a plain prefix needs a delimiter after it. */
	static boolean hasDottedKeysSorted(Set<String> keys, Set<String> arrayContainers) {
		String[] sorted = keys.toArray(new String[0]);
		Arrays.sort(sorted);
		for (int i = 0; i + 1 < sorted.length; i++) {
			String key = sorted[i];
			if (sorted[i + 1].startsWith(key)
					&& (startsWithAny(sorted, key + ".") || startsWithAny(sorted, key + "["))) {
				return true;
			}
		}
		for (String container : arrayContainers) {
			if (startsWithAny(sorted, container + ".")) {
				return true;
			}
		}
		return false;
	}

	/** Whether a key of the sorted array starts with {@code prefix}. */
	static boolean startsWithAny(String[] sorted, String prefix) {
		int i = Arrays.binarySearch(sorted, prefix);
		if (i >= 0) {
			return true;
		}
		i = -i - 1;
		return i < sorted.length && sorted[i].startsWith(prefix);
	}

	/** V7: same TreeSet as upstream, only made exact. */
	static boolean hasDottedKeysTreeExact(Set<String> keys, Set<String> arrayContainers) {
		TreeSet<String> sorted = new TreeSet<>(keys);
		for (String key : sorted) {
			String next = sorted.higher(key);
			if (next != null && next.startsWith(key)) {
				String dot = sorted.ceiling(key + "."), bracket = sorted.ceiling(key + "[");
				if ((dot != null && dot.startsWith(key + ".")) || (bracket != null && bracket.startsWith(key + "["))) {
					return true;
				}
			}
		}
		for (String container : arrayContainers) {
			String next = sorted.ceiling(container + ".");
			if (next != null && next.startsWith(container + ".")) {
				return true;
			}
		}
		return false;
	}

	static List<DottedKey> v6Sorted(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = hasDottedKeysSorted(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}

	static List<DottedKey> v7TreeExact(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = hasDottedKeysTreeExact(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}


	/** Fast path: without '.' or '[' no key can be dotted, so the sort is not needed. */
	static boolean anyDelimiter(Set<String> keys) {
		for (String key : keys) {
			if (key.indexOf('.') >= 0 || key.indexOf('[') >= 0) {
				return true;
			}
		}
		return false;
	}

	static List<DottedKey> v8FastSorted(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = anyDelimiter(keys) && hasDottedKeysSorted(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}

	static List<DottedKey> v9FastTree(Set<String> keys) {
		Set<String> ac = arrayContainers(keys);
		boolean gate = anyDelimiter(keys) && hasDottedKeys(keys, ac);
		List<DottedKey> out = new ArrayList<>(keys.size());
		for (String k : keys) out.add(gate ? dottedKey(k, keys, ac) : DottedKey.NONE);
		return out;
	}

	// ---- data sets ----------------------------------------------------------------------
	/** Flat keys that share plain prefixes, like translation catalogs (city codes). */
	static Set<String> flatCatalog(int n) {
		Set<String> s = new LinkedHashSet<>();
		Random r = new Random(1);
		while (s.size() < n) {
			int len = 2 + r.nextInt(2);
			StringBuilder b = new StringBuilder("catalog_city_");
			for (int i = 0; i < len; i++) b.append((char) ('a' + r.nextInt(26)));
			s.add(b.toString());
		}
		return s;
	}

	/** Typical Spring Boot style keys: dotted, a few arrays, no key is a prefix of another. */
	static Set<String> springStyle(int n) {
		Set<String> s = new LinkedHashSet<>();
		Random r = new Random(2);
		String[] seg = { "server", "spring", "datasource", "cache", "client", "timeout", "url", "pool", "retry",
				"feature", "endpoint", "auth", "metrics", "tags", "limits" };
		while (s.size() < n) {
			int depth = 3 + r.nextInt(3);
			StringBuilder b = new StringBuilder("app");
			for (int i = 0; i < depth; i++) b.append('.').append(seg[r.nextInt(seg.length)]).append(r.nextInt(20));
			if (r.nextInt(10) == 0) b.append('[').append(r.nextInt(3)).append(']');
			b.append(".value");
			s.add(b.toString());
		}
		return s;
	}

	/** Spring style plus one real conflict, so every variant must take the slow path. */
	static Set<String> springWithConflict(int n) {
		Set<String> s = springStyle(n);
		String any = s.iterator().next();
		s.add(any.substring(0, any.indexOf('.', 4)));
		return s;
	}

	/** Random small key sets that hit every branch: prefixes, arrays, array elements. */
	static Set<String> randomTricky(Random r) {
		String[] atoms = { "a", "b", "c", "ab", "a.b", "a.b.c", "a[0]", "a[0].b", "a.b[0]", "a.b[1].c", "a[0].b[0]",
				"hub.server", "hub.server.timeout.millis", "x_y", "x_yz", "x[1]", "x[1].y", "x.y", "b.c.d", "b.c" };
		Set<String> s = new LinkedHashSet<>();
		int n = 1 + r.nextInt(8);
		for (int i = 0; i < n; i++) s.add(atoms[r.nextInt(atoms.length)]);
		return s;
	}

	// ---- harness ------------------------------------------------------------------------
	interface Variant { List<DottedKey> run(Set<String> keys); }

	static double nsPerCall(Variant v, Set<String> keys, int iters) {
		for (int i = 0; i < iters; i++) v.run(keys); // warm up
		long best = Long.MAX_VALUE;
		for (int round = 0; round < 5; round++) {
			long t0 = System.nanoTime();
			for (int i = 0; i < iters; i++) v.run(keys);
			best = Math.min(best, System.nanoTime() - t0);
		}
		return (double) best / iters;
	}

	public static void main(String[] args) {
		// 1. Equivalence: every variant must give the same DottedKey for every key.
		Random r = new Random(42);
		int checked = 0;
		for (int t = 0; t < 200_000; t++) {
			Set<String> keys = randomTricky(r);
			List<DottedKey> a = current(keys), b = v1ExactGate(keys), c = v2NoGate(keys), d = v3HashedGate(keys), e6 = v6Sorted(keys), e7 = v7TreeExact(keys);
			Set<String> acx = arrayContainers(keys);
			if (hasDottedKeysSorted(keys, acx) != hasDottedKeysExact(keys, acx)) throw new AssertionError("V6 gate not exact for " + keys);
			if (!a.equals(b) || !a.equals(c) || !a.equals(d) || !a.equals(e6) || !a.equals(e7) || !a.equals(v8FastSorted(keys)) || !a.equals(v9FastTree(keys))) {
				throw new AssertionError("Mismatch for " + keys + ": " + a + " / " + b + " / " + c);
			}
			checked++;
		}
		for (Set<String> keys : List.of(flatCatalog(5000), springStyle(2000), springWithConflict(2000))) {
			if (!current(keys).equals(v1ExactGate(keys)) || !current(keys).equals(v2NoGate(keys)) || !current(keys).equals(v3HashedGate(keys))) {
				throw new AssertionError("Mismatch on a large set");
			}
		}
		System.out.println("equivalence: OK (" + checked + " random key sets + 3 large sets)");

		// 2. Gate results, to explain the costs.
		Map<String, Set<String>> sets = new LinkedHashMap<>();
		sets.put("flat catalog, 5000 keys", flatCatalog(5000));
		sets.put("spring style, 2000 keys", springStyle(2000));
		sets.put("spring + 1 conflict, 2000", springWithConflict(2000));
		System.out.printf("%-28s %9s %9s %10s %10s %10s %10s %12s %12s%n", "data set", "gate now", "gate V1", "now us", "V1 us", "V2 us", "V3 us", "arrayCont us", "gate now us");
		for (var e : sets.entrySet()) {
			Set<String> k = e.getValue();
			Set<String> ac = arrayContainers(k);
			int iters = 400;
			double now = nsPerCall(DottedKeyBench::current, k, iters) / 1000;
			double v1 = nsPerCall(DottedKeyBench::v1ExactGate, k, iters) / 1000;
			double v2 = nsPerCall(DottedKeyBench::v2NoGate, k, iters) / 1000;
			double v3 = nsPerCall(DottedKeyBench::v3HashedGate, k, iters) / 1000;
			double acu = nsPerCall(DottedKeyBench::onlyArrayContainers, k, iters) / 1000;
			double gn = nsPerCall(DottedKeyBench::onlyGateNow, k, iters) / 1000;
			System.out.printf("%-28s %9s %9s %10.1f %10.1f %10.1f %10.1f %12.1f %12.1f%n", e.getKey(), hasDottedKeys(k, ac),
					hasDottedKeysExact(k, ac), now, v1, v2, v3, acu, gn);
		}
	}

}
