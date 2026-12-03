import java.nio.file.*; import java.util.*;
public class RealKeys {
	public static void main(String[] a) throws Exception {
		System.out.printf("%-18s %6s %8s %8s %-28s %9s %9s%n","file","keys","gateNow","gateExact","first plain-prefix pair","now us","noGate us");
		for (String f : a) {
			List<String> lines = Files.readAllLines(Path.of(f));
			Set<String> keys = new LinkedHashSet<>(lines); keys.remove("");
			Set<String> ac = DottedKeyBench.arrayContainers(keys);
			boolean now = DottedKeyBench.hasDottedKeys(keys, ac), ex = DottedKeyBench.hasDottedKeysExact(keys, ac);
			String pair = "-";
			TreeSet<String> s = new TreeSet<>(keys);
			for (String k : s) { String n = s.higher(k); if (n != null && n.startsWith(k)) { pair = k.replaceAll("^.*_", "…_") + " < " + n.replaceAll("^.*_", "…_"); break; } }
			double t1 = DottedKeyBench.nsPerCall(DottedKeyBench::current, keys, 300) / 1000, t2 = DottedKeyBench.nsPerCall(DottedKeyBench::v2NoGate, keys, 300) / 1000;
			System.out.printf("%-18s %6d %8s %8s %-28s %9.1f %9.1f%n", Path.of(f).getFileName().toString().replace(".keys",""), keys.size(), now, ex, pair, t1, t2);
		}
	}
}
