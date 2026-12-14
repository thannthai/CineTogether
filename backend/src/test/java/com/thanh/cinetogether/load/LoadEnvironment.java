package com.thanh.cinetogether.load;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What the load tests run against: a PostgreSQL container, a stand-in for the movie provider, and the application as its own process
 * ({@link LoadServer}) with a small heap and few processors, like a free hosting plan. One instance is shared by every load test of the
 * run. The numbers it gives are relative: the clients, the server and the database share one machine, with no network between them.
 *
 * <p>Settings (pass with {@code -Dload.x=y} to {@code ./gradlew loadTest}): {@code load.server.heap} in MB (default 384),
 * {@code load.server.cpus} (default 2), {@code load.pool} (the server's database pool, default 5 like production).
 */
final class LoadEnvironment {

    private static LoadEnvironment shared;

    static synchronized LoadEnvironment shared() {
        if (shared == null) {
            shared = new LoadEnvironment();
            Runtime.getRuntime().addShutdownHook(new Thread(shared::close));
            shared.start();
        }
        return shared;
    }

    record Sample(long atMillis, double cpu, long heapBytes, int threads, int poolActive, int poolPending) {
    }

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID METRICS_USER = UUID.fromString("00000000-0000-0000-0000-00000000a11c");

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ConcurrentLinkedQueue<Sample> samples = new ConcurrentLinkedQueue<>();
    private PostgreSQLContainer postgres;
    private HikariDataSource dataSource;
    private HttpServer provider;
    private volatile long providerDelayMillis;
    private Process server;
    private int port;
    private ScheduledExecutorService sampler;

    private LoadEnvironment() {
    }

    // ---- what the tests use ----

    int port() {
        return port;
    }

    String baseUrl() {
        return "http://localhost:" + port;
    }

    JdbcClient jdbc() {
        return JdbcClient.create(dataSource);
    }

    PostgreSQLContainer postgres() {
        return postgres;
    }

    // How long the stand-in for the movie provider takes to answer (0 for at once).
    void providerDelay(long millis) {
        providerDelayMillis = millis;
    }

    List<Sample> samplesSince(long sinceMillis) {
        return samples.stream().filter(sample -> sample.atMillis() >= sinceMillis).toList();
    }

    boolean serverAlive() {
        return server != null && server.isAlive();
    }

    // The health endpoint as a client sees it: the status code, or -1 when nothing answers in time.
    int healthStatus() {
        return statusOf("/actuator/health");
    }

    // The liveness check, the one the hosting platform restarts the service by.
    int livenessStatus() {
        return statusOf("/actuator/health/liveness");
    }

    private int statusOf(String path) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path)).timeout(Duration.ofSeconds(3)).build();
            return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException | InterruptedException | RuntimeException e) {
            return -1;
        }
    }

    // Stops the server abruptly, as a crash or a platform restart does, and starts a new one on the same port and database.
    void restartServer() throws Exception {
        stopServer();
        startServer();
    }

    void stopServer() throws InterruptedException {
        if (server != null) {
            server.destroyForcibly();
            server.waitFor(20, TimeUnit.SECONDS);
        }
        if (inDocker()) {
            // The client process above is only the `docker run` command: the container itself has to be killed.
            runQuietly("docker", "kill", CONTAINER);
        }
    }

    // With -Dload.server.docker=true the server runs in a container whose CPU and memory are limited like a small hosting plan
    // (-Dload.server.docker.cpus=0.1 and .memory=512m, the free plan of Render), to see how the application behaves there instead of on a
    // developer machine. The JVM is told to size itself from the container (MaxRAMPercentage), as the Dockerfile does.
    private static final String CONTAINER = "cinetogether-load-server";

    private static boolean inDocker() {
        return Boolean.getBoolean("load.server.docker");
    }

    private static void runQuietly(String... command) {
        try {
            new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor(30, TimeUnit.SECONDS);
        } catch (IOException | InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private List<String> dockerCommand(List<String> javaArgs) {
        Path gradleHome = Path.of(System.getProperty("user.home"), ".gradle");
        Path buildDir = Path.of("build").toAbsolutePath();
        List<String> command = new ArrayList<>(List.of("docker", "run", "--rm", "--name", CONTAINER,
                // Starting from the classpath of a build, over a folder shared with the host, takes far longer at a tenth of a processor than the
                // packaged jar does on the hosting plan: it starts with more (startup.cpus) and is cut down to the plan's once it is healthy.
                "--cpus=" + System.getProperty("load.server.docker.startup.cpus", "2"),
                "--memory=" + System.getProperty("load.server.docker.memory", "512m"),
                "-p", port + ":" + port,
                // The classpath of this test run is used as it is: the same paths are made visible inside the container.
                "-v", buildDir + ":" + buildDir + ":ro", "-v", gradleHome + ":" + gradleHome + ":ro",
                "-e", "SUPABASE_URL=https://load-test.invalid",
                // The JVM settings of the container (-Dload.server.docker.jvm="..."): the default is what the Dockerfile gives it today.
                "-e", "JAVA_TOOL_OPTIONS=" + System.getProperty("load.server.docker.jvm", "-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"),
                "eclipse-temurin:21-jre", "java"));
        command.addAll(javaArgs);
        return command;
    }

    void startServer() throws Exception {
        List<String> command = new ArrayList<>();
        if (!inDocker()) {
            command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            command.add("-Xmx" + System.getProperty("load.server.heap", "384") + "m");
            command.add("-XX:ActiveProcessorCount=" + System.getProperty("load.server.cpus", "2"));
            command.add("-XX:+ExitOnOutOfMemoryError");
        }
        command.add("-cp");
        command.add(System.getProperty("java.class.path"));
        command.add(LoadServer.class.getName());
        command.add("--server.port=" + port);
        // From inside a container the machine running the tests is host.docker.internal.
        String hostName = inDocker() ? "host.docker.internal" : "localhost";
        command.add("--spring.datasource.url=" + (inDocker() ? postgres.getJdbcUrl().replaceFirst("//[^:/]+:", "//host.docker.internal:") : postgres.getJdbcUrl()));
        command.add("--spring.datasource.username=" + postgres.getUsername());
        command.add("--spring.datasource.password=" + postgres.getPassword());
        command.add("--spring.datasource.hikari.maximum-pool-size=" + System.getProperty("load.pool", "5"));
        command.add("--management.endpoints.web.exposure.include=health,metrics");
        command.add("--app.rate-limit.public-rooms.max-requests=1000000");
        // Every load client is one address and a few users make many calls: the limits per address and per user are not what is measured here.
        command.add("--app.websocket.max-pending-per-address=1000000");
        command.add("--app.rate-limit.rooms.create.max-requests=1000000");
        command.add("--app.rate-limit.rooms.entry.max-requests=1000000");
        command.add("--app.catalog.kkphim.base-url=http://" + hostName + ":" + provider.getAddress().getPort());
        // More settings of the application, separated by spaces (-Dload.server.args="--server.tomcat.threads.max=50").
        for (String extra : System.getProperty("load.server.args", "").split("\\s+")) {
            if (!extra.isBlank()) {
                command.add(extra);
            }
        }
        command.add("--logging.level.root=WARN");
        command.add("--logging.level.com.thanh.cinetogether=INFO");
        File logDir = new File("build/load-logs");
        logDir.mkdirs();
        File log = new File(logDir, "server.log");
        if (inDocker()) {
            runQuietly("docker", "rm", "-f", CONTAINER);
            command = dockerCommand(command);
        }
        ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log));
        builder.environment().put("SUPABASE_URL", "https://load-test.invalid");
        server = builder.start();
        waitUntilHealthy(log);
        if (inDocker()) {
            String cpus = System.getProperty("load.server.docker.cpus", "0.1");
            runQuietly("docker", "update", "--cpus=" + cpus, CONTAINER);
        }
    }

    // ---- start and stop ----

    private void start() {
        try {
            postgres = new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
            postgres.start();
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl(postgres.getJdbcUrl());
            config.setUsername(postgres.getUsername());
            config.setPassword(postgres.getPassword());
            config.setMaximumPoolSize(4);
            dataSource = new HikariDataSource(config);
            startProvider();
            port = freePort();
            Files.deleteIfExists(Path.of("build/load-logs/server.log"));
            startServer();
            sampler = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "load-sampler");
                thread.setDaemon(true);
                return thread;
            });
            sampler.scheduleAtFixedRate(this::sample, 1, 1, TimeUnit.SECONDS);
        } catch (Exception e) {
            close();
            throw new IllegalStateException("The load environment could not start", e);
        }
    }

    private void startProvider() throws IOException {
        // Reachable from a container too when the server runs in one.
        provider = inDocker() ? HttpServer.create(new java.net.InetSocketAddress(0), 0) : HttpServer.create(new java.net.InetSocketAddress("localhost", 0), 0);
        provider.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        provider.createContext("/", exchange -> {
            try {
                Thread.sleep(providerDelayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "{\"movie\":{\"name\":\"Load\",\"slug\":\"load\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        provider.start();
    }

    private void waitUntilHealthy(File log) throws Exception {
        // A server with a tenth of a processor needs minutes to start (the free plan of Render measured about 143 s).
        long deadline = System.nanoTime() + Duration.ofSeconds(Long.getLong("load.server.startup.seconds", inDocker() ? 600L : 150L)).toNanos();
        while (System.nanoTime() < deadline) {
            if (!server.isAlive()) {
                throw new IllegalStateException("The load server stopped while starting; see " + log);
            }
            if (healthStatus() == 200) {
                return;
            }
            Thread.sleep(500);
        }
        throw new IllegalStateException("The load server did not become healthy in time; see " + log);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    // ---- what the server reports about itself ----

    private void sample() {
        try {
            samples.add(new Sample(System.currentTimeMillis(), metric("process.cpu.usage", null), (long) metric("jvm.memory.used", "area:heap"),
                    (int) metric("jvm.threads.live", null), (int) metric("hikaricp.connections.active", null),
                    (int) metric("hikaricp.connections.pending", null)));
        } catch (Exception e) {
            // The server is busy, paused or restarting: there is no sample for this second, which is itself a result.
        }
    }

    private double metric(String name, String tag) throws Exception {
        String url = baseUrl() + "/actuator/metrics/" + name + (tag == null ? "" : "?tag=" + tag);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(2))
                .header("Authorization", "Bearer " + LoadServerConfig.tokenFor(METRICS_USER)).build();
        JsonNode body = JSON.readTree(http.send(request, HttpResponse.BodyHandlers.ofString()).body());
        return body.path("measurements").path(0).path("value").asDouble();
    }

    void close() {
        if (sampler != null) {
            sampler.shutdownNow();
        }
        if (server != null) {
            server.destroyForcibly();
        }
        if (inDocker()) {
            runQuietly("docker", "kill", CONTAINER);
        }
        if (provider != null) {
            provider.stop(0);
        }
        if (dataSource != null) {
            dataSource.close();
        }
        if (postgres != null) {
            postgres.stop();
        }
    }

}
