package com.thanh.cinetogether.load;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/** Percentiles of a list of times, and a place to write the results so they survive the test run. */
final class Stats {

    private static final Path RESULTS = Path.of("build/load-results/results.md");

    private Stats() {
    }

    record Summary(int count, double p50, double p95, double p99, double max) {

        @Override
        public String toString() {
            return count == 0 ? "no data" : String.format("n=%d p50=%.0f p95=%.0f p99=%.0f max=%.0f ms", count, p50, p95, p99, max);
        }

    }

    // Times in nanoseconds in, milliseconds out.
    static Summary summarize(List<Long> nanos) {
        if (nanos.isEmpty()) {
            return new Summary(0, 0, 0, 0, 0);
        }
        long[] sorted = nanos.stream().mapToLong(Long::longValue).sorted().toArray();
        return new Summary(sorted.length, at(sorted, 0.50), at(sorted, 0.95), at(sorted, 0.99), sorted[sorted.length - 1] / 1e6);
    }

    private static double at(long[] sorted, double fraction) {
        int index = (int) Math.min(sorted.length - 1, Math.ceil(fraction * sorted.length) - 1);
        return sorted[Math.max(index, 0)] / 1e6;
    }

    static String serverSummary(List<LoadEnvironment.Sample> samples) {
        if (samples.isEmpty()) {
            return "server: no samples";
        }
        double cpuAvg = samples.stream().mapToDouble(LoadEnvironment.Sample::cpu).average().orElse(0);
        double cpuMax = samples.stream().mapToDouble(LoadEnvironment.Sample::cpu).max().orElse(0);
        long heapMax = samples.stream().mapToLong(LoadEnvironment.Sample::heapBytes).max().orElse(0);
        int threadsMax = samples.stream().mapToInt(LoadEnvironment.Sample::threads).max().orElse(0);
        int activeMax = samples.stream().mapToInt(LoadEnvironment.Sample::poolActive).max().orElse(0);
        int pendingMax = samples.stream().mapToInt(LoadEnvironment.Sample::poolPending).max().orElse(0);
        return String.format("server: cpu avg %.0f%% max %.0f%%, heap max %d MB, threads max %d, pool active max %d, pool pending max %d (%d samples)",
                cpuAvg * 100, cpuMax * 100, heapMax / (1024 * 1024), threadsMax, activeMax, pendingMax, samples.size());
    }

    // Prints a result and appends it to build/load-results/results.md.
    static void report(String scenario, String... lines) {
        StringBuilder text = new StringBuilder("\n## ").append(scenario).append(" (").append(LocalDateTime.now().withNano(0)).append(")\n\n");
        Arrays.stream(lines).forEach(line -> text.append("- ").append(line).append('\n'));
        System.out.print(text);
        try {
            Files.createDirectories(RESULTS.getParent());
            Files.writeString(RESULTS, text.toString(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.out.println("(the result could not be written to " + RESULTS + ": " + e + ")");
        }
    }

}
