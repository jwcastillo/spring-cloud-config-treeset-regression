import java.util.*;
public class Sweep {
	static long sink;
	static Set<String> spring(int n, int depth, long seed) {
		Set<String> s = new LinkedHashSet<>(); Random r = new Random(seed);
		String[] seg = { "server", "spring", "datasource", "cache", "client", "timeout", "url", "pool", "retry", "feature", "endpoint", "auth", "metrics", "tags", "limits" };
		while (s.size() < n) {
			StringBuilder b = new StringBuilder("app");
			for (int i = 0; i < depth; i++) b.append('.').append(seg[r.nextInt(seg.length)]).append(r.nextInt(30));
			if (r.nextInt(10) == 0) b.append('[').append(r.nextInt(3)).append(']');
			s.add(b.append(".value").toString());
		}
		return s;
	}
	static Set<String> catalog(int n, long seed) {
		Set<String> s = new LinkedHashSet<>(); Random r = new Random(seed);
		while (s.size() < n) { StringBuilder b = new StringBuilder("catalog_item_"); int len = 3 + r.nextInt(2); for (int i = 0; i < len; i++) b.append((char) ('a' + r.nextInt(26))); s.add(b.toString()); }
		return s;
	}
	static double time(DottedKeyBench.Variant v, Set<String> k) {
		int iters = Math.max(20, 400_000 / k.size());
		for (int i = 0; i < iters; i++) sink += v.run(k).size();
		long best = Long.MAX_VALUE;
		for (int r = 0; r < 5; r++) { long t0 = System.nanoTime(); for (int i = 0; i < iters; i++) sink += v.run(k).hashCode(); best = Math.min(best, System.nanoTime() - t0); }
		return best / 1000.0 / iters;
	}
	public static void main(String[] a) {
		System.out.printf("%-26s %6s %6s %9s %9s %9s %8s %8s%n", "data set", "gate", "exact", "now us", "fast+tree", "fast+sort", "f+t/now", "f+s/now");
		for (int n : new int[] { 100, 2000, 20000 }) {
			for (int depth : new int[] { 3, 8, 15 }) {
				Set<String> k = spring(n, depth, n + depth);
				row("spring n=" + n + " depth=" + depth, k);
				Set<String> c = new LinkedHashSet<>(k); String any = k.iterator().next(); c.add(any.substring(0, any.lastIndexOf('.'))); // one real conflict
				row("  + 1 conflict", c);
			}
			row("catalog n=" + n, catalog(n, n));
		}
		System.out.println("sink " + (sink & 1));
	}
	static void row(String name, Set<String> k) {
		Set<String> ac = DottedKeyBench.arrayContainers(k);
		double now = time(DottedKeyBench::current, k), ft = time(DottedKeyBench::v9FastTree, k), fs = time(DottedKeyBench::v8FastSorted, k);
		System.out.printf("%-26s %6s %6s %9.1f %9.1f %9.1f %8.2f %8.2f%n", name, DottedKeyBench.hasDottedKeys(k, ac), DottedKeyBench.hasDottedKeysSorted(k, ac), now, ft, fs, ft / now, fs / now);
	}
}
