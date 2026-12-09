// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.

package com.multiclouddb.samples.changefeed;

import com.multiclouddb.samples.ConfigLoader;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.multiclouddb.api.Capability;
import com.multiclouddb.api.CapabilitySet;
import com.multiclouddb.api.MulticloudDbClient;
import com.multiclouddb.api.MulticloudDbClientFactory;
import com.multiclouddb.api.MulticloudDbKey;
import com.multiclouddb.api.ProviderId;
import com.multiclouddb.api.ResourceAddress;
import com.multiclouddb.api.changefeed.ChangeEvent;
import com.multiclouddb.api.changefeed.ChangeFeedCursor;
import com.multiclouddb.api.changefeed.ChangeFeedPage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Portable change-feed sample demonstrating the SDK's pull-mode change-feed
 * primitives: {@code listCursors}, {@code readChanges}, and the opaque
 * cursor-token round-trip.
 * <p>
 * Change Feed is currently disabled on all providers by the pinned SDK.
 * The capability check below prevents feed execution.
 * <p>
 * Usage:
 *
 * <pre>
 *   # Default: Cosmos DB emulator (uses change-feed-cosmos.properties)
 *   java -cp target/multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar \
 *        com.multiclouddb.samples.changefeed.ChangeFeedSample
 *
 *   # Live Cosmos account (master-key auth)
 *   #   1. cp src/main/resources/change-feed-cosmos-cloud.properties.template \
 *   #         src/main/resources/change-feed-cosmos-cloud.properties
 *   #      (then fill in endpoint+key — the runtime file must live under
 *   #       src/main/resources/ as an external classpath entry after the JAR;
 *   #       the runtime file is gitignored and must not be packaged)
 *   #   2. mvn clean package -DskipTests
 *   java -Dmulticlouddb.config=change-feed-cosmos-cloud.properties \
 *        -cp target/multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar \
 *        com.multiclouddb.samples.changefeed.ChangeFeedSample
 * </pre>
 *
 * <h3>External resource prerequisites</h3>
 * Prepare databases, containers/tables, Cosmos AVAD/backup configuration and
 * DynamoDB NEW_AND_OLD_IMAGES streams outside the sample. Neither the SDK nor
 * this sample creates or alters resources. Preparation does not bypass the
 * current Change Feed capability restriction.
 * This sample uses a dedicated database ({@code multiclouddb-sdk-for-java-changefeed})
 * and container ({@code change-feed-demo}) to avoid conflicting with non-AVAD
 * containers created by other sample runs. Both names are configurable via
 * the {@code multiclouddb.database} / {@code multiclouddb.collection}
 * properties in {@code change-feed-cosmos.properties}.
 */
public class ChangeFeedSample {

    private static final Logger log = LoggerFactory.getLogger(ChangeFeedSample.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String DEFAULT_CONFIG = "change-feed-cosmos.properties";
    private static final String DEFAULT_DATABASE = "multiclouddb-sdk-for-java-changefeed";
    private static final String DEFAULT_COLLECTION = "change-feed-demo";
    private static final int WRITER_OPERATIONS = 6;

    public static void main(String[] args) throws Exception {
        ConfigLoader.AppConfig appConfig = ConfigLoader.load(DEFAULT_CONFIG);
        ProviderId provider = appConfig.sdk().provider();

        log.info("=== Multicloud DB Change Feed Sample ===");
        log.info("Provider: {}", provider.displayName());

        boolean isCosmosEmulator = ProviderId.COSMOS.equals(provider)
                && ChangeFeedSampleSupport.isLocalEndpoint(
                        appConfig.sdk().connection().get("endpoint"));
        if (ProviderId.COSMOS.equals(provider)) {
            log.info("Mode    : {}", isCosmosEmulator ? "EMULATOR" : "LIVE");
        }

        String database = appConfig.property("multiclouddb.database", DEFAULT_DATABASE);
        String collection = appConfig.property("multiclouddb.collection", DEFAULT_COLLECTION);
        ResourceAddress address = new ResourceAddress(database, collection);

        try (MulticloudDbClient client = MulticloudDbClientFactory.create(appConfig.sdkWithoutExtendedRetention())) {

            // Bail out early if the active provider doesn't support change feed.
            CapabilitySet caps = client.capabilities();
            if (!caps.isSupported(Capability.CHANGE_FEED)) {
                log.error("Change feed is not supported on {}.", provider.displayName());
                log.error("Change Feed is temporarily disabled in the pinned SDK on all providers.");
                return;
            }

            log.info("--- Using pre-created resources '{}/{}' ---", database, collection);

            // === 2. List cursors at the live tip ===
            // No events committed before this call will be surfaced.
            log.info("--- listCursors (live tip) ---");
            List<ChangeFeedCursor> cursors = client.listCursors(address).result();
            log.info("  Discovered {} partition cursor(s)", cursors.size());
            for (int i = 0; i < cursors.size(); i++) {
                String token = cursors.get(i).toToken(value -> {
                    try {
                        return MAPPER.writeValueAsString(value);
                    } catch (JsonProcessingException failure) {
                        throw new UncheckedIOException("Could not serialize change-feed cursor", failure);
                    }
                });
                log.info("  cursor-{}: {}…", i, token.substring(0, Math.min(80, token.length())));
            }
            if (cursors.isEmpty()) {
                log.error("  No partition cursors returned. The container exists but the "
                        + "provider did not report any feed ranges — likely a configuration or "
                        + "change-feed-mode mismatch. Aborting sample.");
                return;
            }

            // === 3. Spawn a writer thread that produces CREATE/UPDATE/DELETE events ===
            AtomicBoolean writerDone = new AtomicBoolean(false);
            Thread writer = new Thread(() -> runWriter(client, address, writerDone),
                    "change-feed-writer");
            writer.setDaemon(true);
            writer.start();

            // === 4. Drain change events until the writer is done AND every cursor is caught up ===
            log.info("--- readChanges (consuming events) ---");
            int totalEvents = drainAll(client, address, cursors, writerDone);
            writer.join();
            log.info("  Total events observed: {}", totalEvents);

            // === 5. Cursor-token round-trip: persist + resume ===
            log.info("--- Cursor token round-trip ---");
            List<ChangeFeedCursor> tipCursors = client.listCursors(address).result();
            if (tipCursors.isEmpty()) {
                log.error("  No partition cursors returned; skipping token round-trip.");
            } else {
                ChangeFeedCursor liveTip = tipCursors.get(0);
                String token = liveTip.toToken(value -> {
                    try {
                        return MAPPER.writeValueAsString(value);
                    } catch (JsonProcessingException failure) {
                        throw new UncheckedIOException("Could not serialize change-feed cursor", failure);
                    }
                });
                log.info("  Persisted token (truncated): {}...", token.substring(0, Math.min(60, token.length())));
                ChangeFeedCursor resumed = ChangeFeedCursor.fromToken(token, (json, type) -> {
                    try {
                        return MAPPER.readValue(json, type);
                    } catch (JsonProcessingException failure) {
                        throw new UncheckedIOException("Could not deserialize change-feed cursor", failure);
                    }
                });
                ChangeFeedPage page = client.readChanges(address, resumed);
                log.info("  Resumed cursor read {} event(s); hasMore={}, terminal={}",
                        page.events().size(), page.hasMore(), page.isTerminal());
            }

            log.info("=== Sample complete ===");
        }
    }

    // ── Writer thread ────────────────────────────────────────────────────────

    private static void runWriter(MulticloudDbClient client,
                                  ResourceAddress address,
                                  AtomicBoolean done) {
        try {
            // Small pause so the consumer hits the loop first and we exercise
            // the "wait at live tip" path at least once.
            Thread.sleep(500);

            for (int i = 1; i <= WRITER_OPERATIONS; i++) {
                MulticloudDbKey key = MulticloudDbKey.of("cf-" + i, "cf-" + i);
                Map<String, Object> doc = Map.of(
                        "title", "Event " + i,
                        "iteration", i);
                client.upsert(address, key, doc);
                log.info("  [writer] upsert cf-{}", i);
                Thread.sleep(200);
            }

            // One UPDATE on cf-1 to demonstrate the UPDATE event type.
            MulticloudDbKey first = MulticloudDbKey.of("cf-1", "cf-1");
            client.upsert(address, first, Map.of("title", "Event 1 (updated)", "iteration", 99));
            log.info("  [writer] update cf-1");
            Thread.sleep(200);

            // One DELETE to demonstrate the DELETE event type. DELETE events
            // require externally configured AVAD on Cosmos and
            // a NEW_AND_OLD_IMAGES stream on DynamoDB.
            client.delete(address, first);
            log.info("  [writer] delete cf-1");
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        } finally {
            done.set(true);
        }
    }

    // ── Consumer: one thread per cursor (parallel partition consumption) ────

    /**
     * Spawns one consumer thread per cursor. Each thread independently polls
     * its partition until the writer signals done AND the cursor reports no
     * more events. Returns total events consumed across all threads.
     */
    private static int drainAll(MulticloudDbClient client,
                                ResourceAddress address,
                                List<ChangeFeedCursor> initial,
                                AtomicBoolean writerDone) throws InterruptedException {
        AtomicInteger total = new AtomicInteger(0);
        CountDownLatch allDone = new CountDownLatch(initial.size());
        List<Thread> consumers = new ArrayList<>(initial.size());

        for (int i = 0; i < initial.size(); i++) {
            final int cursorIndex = i;
            final ChangeFeedCursor startCursor = initial.get(i);
            Thread consumer = new Thread(() -> {
                ChangeFeedCursor cursor = startCursor;
                long deadline = System.currentTimeMillis() + 30_000L;
                try {
                    while (System.currentTimeMillis() < deadline) {
                        ChangeFeedPage page = client.readChanges(address, cursor);
                        for (ChangeEvent ev : page.events()) {
                            log.info("  [cursor-{}] {} {} @ {}",
                                    cursorIndex,
                                    String.format("%-6s", ev.type()),
                                    ev.key(), ev.commitTimestamp());
                            total.incrementAndGet();
                        }
                        cursor = page.nextCursor();
                        if (writerDone.get() && !page.hasMore()) {
                            break;
                        }
                        if (!page.hasMore()) {
                            Thread.sleep(250);
                        }
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                } finally {
                    allDone.countDown();
                }
            }, "cursor-consumer-" + cursorIndex);
            consumer.setDaemon(true);
            consumers.add(consumer);
            consumer.start();
        }

        log.info("  Started {} parallel consumer thread(s).", consumers.size());
        allDone.await();
        return total.get();
    }
}
