// Copyright (c) Microsoft Corporation. All rights reserved.
// Licensed under the MIT License.
package com.multiclouddb.samples.serialization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.multiclouddb.api.Capability;
import com.multiclouddb.api.DocumentResult;
import com.multiclouddb.api.MulticloudDbClient;
import com.multiclouddb.api.MulticloudDbClientConfig;
import com.multiclouddb.api.MulticloudDbClientFactory;
import com.multiclouddb.api.MulticloudDbException;
import com.multiclouddb.api.MulticloudDbKey;
import com.multiclouddb.api.OperationDiagnostics;
import com.multiclouddb.api.OperationResponse;
import com.multiclouddb.api.QueryPage;
import com.multiclouddb.api.QueryRequest;
import com.multiclouddb.api.ResourceAddress;
import com.multiclouddb.api.ResourceConsumption;
import com.multiclouddb.samples.ConfigLoader;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Order -> Jackson Map -> public SDK -> Map -> Order, using a configured Cosmos/Dynamo test target. */
public final class ComplexPojoSample {
    // Edit this synthetic input to see exactly which nested data the sample exercises.
    static final String ORDER_JSON = """
            {
              "orderId": "synthetic-order-baseline",
              "runId": "replaced-at-runtime",
              "revision": 1,
              "status": "NEW",
              "customer": {
                "name": "Synthetic Customer",
                "address": {"city": "Example City", "postalCode": "00123"}
              },
              "items": [
                {"sku": "SYNTHETIC-A", "quantity": 2, "unitPrice": 50.25, "tags": ["demo", "fragile"]},
                {"sku": "SYNTHETIC-B", "quantity": 1, "unitPrice": 25.00, "tags": []}
              ],
              "labels": {"channel": "sample", "region": "test"},
              "optionalFields": {"giftMessage": null},
              "placedAt": "2026-01-02T03:04:05.123456789Z",
              "deliveryDate": "2026-01-05",
              "note": null,
              "sequence": 12345,
              "externalNumber": 42,
              "total": 125.50
            }
            """;

    // The SDK accepts only Integer/Long/Double numbers. Store arbitrary-precision
    // POJO values as strings, without rounding; Jackson restores their declared types.
    static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .registerModule(new SimpleModule()
                    .addSerializer(BigInteger.class, ToStringSerializer.instance)
                    .addSerializer(BigDecimal.class, ToStringSerializer.instance))
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };

    public static void main(String[] args) {
        try {
            new ComplexPojoSample().run(args);
        } catch (Exception | AssertionError failure) {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            // This is the only error boundary. Never expose native messages, causes or credentials.
            throw new IllegalStateException(safeFailureMessage(failure));
        }
    }

    void run(String[] args) throws Exception {
        String usage = "Usage: cosmos [key|entra] [--existing] | dynamo [--existing]";
        check(args.length >= 1 && args.length <= 3, usage);
        boolean existingResources = args[args.length - 1].equals("--existing");
        int authArgs = args.length - (existingResources ? 1 : 0);
        check(authArgs >= 1 && authArgs <= 2, usage);
        String provider = args[0];
        check(provider.equals("cosmos") || provider.equals("dynamo"), usage);
        check(authArgs == 1 || provider.equals("cosmos")
                && (args[1].equals("key") || args[1].equals("entra")), usage);
        boolean entra = authArgs == 2 && args[1].equals("entra");

        // Use the same properties loader as the other samples.
        ConfigLoader.AppConfig config = ConfigLoader.load("serialization-" + provider + "-cloud.properties");
        MulticloudDbClientConfig sdkConfig = clientConfig(config, provider, entra);
        String runSuffix = UUID.randomUUID().toString();
        String database = config.property("multiclouddb.database")
                + (existingResources ? "" : "-pojo-" + runSuffix);
        String collection = config.property("multiclouddb.collection");
        String runId = config.property("multiclouddb.runPrefix") + "-" + runSuffix;
        ResourceAddress address = new ResourceAddress(database, collection);

        // Keep the exact resource names visible even if provisioning is interrupted.
        System.out.println("RESOURCE database=" + database + " collection=" + collection);
        System.out.println("RESOURCE mode=" + (existingResources
                ? "existing (no provisioning or resource deletion)" : "new per-run resources"));
        System.out.println("DOCUMENT partitionKey=" + runId
                + " ids=jackson-baseline,jackson-paid,jackson-paid-2,jackson-paid-3,jackson-paid-4,jackson-new");
        if (provider.equals("cosmos")) {
            System.out.println("AUTH requested=" + (entra ? "entra (DefaultAzureCredential; account key excluded)" : "key"));
        }
        try (MulticloudDbClient client = MulticloudDbClientFactory.create(sdkConfig)) {
            exercise(client, address, runId, existingResources);
        } catch (Exception | AssertionError failure) {
            // Report the generated resource names, never account credentials.
            System.err.println("Inspect this run's database=" + database + " collection=" + collection);
            System.err.println("Document keys if writes were attempted: "
                    + "partitionKey=" + runId
                    + " ids=jackson-baseline,jackson-paid,jackson-paid-2,jackson-paid-3,jackson-paid-4,jackson-new");
            throw failure;
        }

        System.out.println(existingResources
                ? "PASS: all checks and owned-document cleanup completed; existing resources retained. Do not run resource cleanup."
                : "PASS: all checks and document cleanup completed; resource cleanup is a separate script");
    }

    void exercise(MulticloudDbClient client, ResourceAddress address, String runId, boolean existingResources) throws Exception {
        check(client.capabilities().isSupported(Capability.PARTIAL_UPDATE),
                "This sample requires the PARTIAL_UPDATE capability (Cosmos or Dynamo)");

        // Existing fixtures must already have the required schema; never ensure or create them.
        if (!existingResources) {
            OperationResponse<Void> databaseResponse = client.ensureDatabase(address.database());
            System.out.println("DIAGNOSTICS ensureDatabase " + diagnosticsSummary(databaseResponse.diagnostics()));
            OperationResponse<Void> containerResponse = client.ensureContainer(address);
            System.out.println("DIAGNOSTICS ensureContainer " + diagnosticsSummary(containerResponse.diagnostics()));
            System.out.println("PASS initialize database and container/table");
        }

        // One unique partition per run. Cleanup may delete only this exact, confirmed-created key.
        MulticloudDbKey key = MulticloudDbKey.of(runId, "jackson-baseline");

        // JSON is just a convenient way to build the input POJO; the SDK receives its Map.
        Order original = createOrder(runId, 1);
        Map<String, Object> document = MAPPER.convertValue(original, MAP_TYPE);

        List<MulticloudDbKey> createdKeys = new ArrayList<>();
        Map<String, Order> expectedMatchingOrders = new LinkedHashMap<>();
        try {
            // Record ownership only after create returns successfully, never after an ambiguous failure.
            OperationResponse<Void> createResponse = client.create(address, key, document);
            createdKeys.add(key);
            System.out.println("DIAGNOSTICS create baseline " + diagnosticsSummary(createResponse.diagnostics()));
            System.out.println("PASS create");

            // Same partition, different key and status: read and query must select the right order.
            Order paidOrder = createOrder(runId, 1);
            paidOrder.setOrderId("synthetic-order-paid");
            paidOrder.setStatus(Order.Status.PAID);
            MulticloudDbKey paidKey = MulticloudDbKey.of(runId, "jackson-paid");
            Map<String, Object> paidDocument = MAPPER.convertValue(paidOrder, MAP_TYPE);
            OperationResponse<Void> paidCreateResponse = client.create(address, paidKey, paidDocument);
            createdKeys.add(paidKey);
            expectedMatchingOrders.put(paidOrder.getOrderId(), paidOrder);
            System.out.println("DIAGNOSTICS create PAID order " + diagnosticsSummary(paidCreateResponse.diagnostics()));
            System.out.println("PASS create second order (PAID)");

            // Four more orders make the final query select four PAID orders and exclude two NEW orders.
            for (String seedId : List.of("jackson-paid-2", "jackson-paid-3", "jackson-paid-4", "jackson-new")) {
                Order seedOrder = createOrder(runId, 1);
                seedOrder.setOrderId("synthetic-order-" + seedId);
                seedOrder.setStatus(seedId.equals("jackson-new") ? Order.Status.NEW : Order.Status.PAID);
                MulticloudDbKey seedKey = MulticloudDbKey.of(runId, seedId);
                Map<String, Object> seedDocument = MAPPER.convertValue(seedOrder, MAP_TYPE);
                OperationResponse<Void> seedResponse = client.create(address, seedKey, seedDocument);
                createdKeys.add(seedKey);
                System.out.println("DIAGNOSTICS create " + seedId + " " + diagnosticsSummary(seedResponse.diagnostics()));
                if (seedOrder.getStatus() == Order.Status.PAID) {
                    expectedMatchingOrders.put(seedOrder.getOrderId(), seedOrder);
                }
            }
            System.out.println("PASS create six orders");

            // All six documents exist. This key selects only the first order.
            OperationResponse<DocumentResult> readResponse = client.read(address, key);
            OperationDiagnostics readDiagnostics = readResponse.diagnostics();
            System.out.println("DIAGNOSTICS read after create " + diagnosticsSummary(readDiagnostics));
            DocumentResult readResult = readResponse.result();
            check(readResult != null, "Document not found after create");
            Map<String, Object> returned = readResult.document();
            Map<String, Object> payload = payload(returned);
            checkEquals("read vs original", document, payload);
            Order restored = MAPPER.convertValue(payload, Order.class);
            checkEquals("restored POJO", original, restored);

            // Serialize the modified POJO, but send only the fields we intend to change.
            restored.setStatus(Order.Status.PAID);
            restored.setRevision(2);
            restored.setNote("Paid via POJO");
            Map<String, Object> updatedDocument = MAPPER.convertValue(restored, MAP_TYPE);
            Map<String, Object> pojoFields = Map.of(
                    "status", updatedDocument.get("status"),
                    "revision", updatedDocument.get("revision"),
                    "note", updatedDocument.get("note"));
            OperationResponse<Void> updateResponse = client.update(address, key, pojoFields);
            OperationDiagnostics updateDiagnostics = updateResponse.diagnostics();
            System.out.println("DIAGNOSTICS partial update from POJO " + diagnosticsSummary(updateDiagnostics));

            OperationResponse<DocumentResult> updateReadResponse = client.read(address, key);
            System.out.println("DIAGNOSTICS read after POJO update " + diagnosticsSummary(updateReadResponse.diagnostics()));
            DocumentResult updateResult = updateReadResponse.result();
            check(updateResult != null, "Document not found after POJO update");
            Map<String, Object> afterUpdate = updateResult.document();
            checkEquals("partial update preserves omitted fields", updatedDocument, payload(afterUpdate));
            Order restoredUpdate = MAPPER.convertValue(payload(afterUpdate), Order.class);
            checkEquals("restored updated POJO", restored, restoredUpdate);

            // A direct field Map needs no pre-read. Null is stored, not removed.
            // The labels Map replaces that entire field, so its old region entry disappears.
            Map<String, Object> mapFields = new LinkedHashMap<>();
            mapFields.put("note", null);
            mapFields.put("revision", 3);
            mapFields.put("labels", Map.of("channel", "direct-map"));
            mapFields.put("processingStage", "ready");
            OperationResponse<Void> mapUpdateResponse = client.update(address, key, mapFields);
            System.out.println("DIAGNOSTICS partial update from Map " + diagnosticsSummary(mapUpdateResponse.diagnostics()));

            OperationResponse<DocumentResult> mapReadResponse = client.read(address, key);
            System.out.println("DIAGNOSTICS read after Map update " + diagnosticsSummary(mapReadResponse.diagnostics()));
            DocumentResult mapUpdateResult = mapReadResponse.result();
            check(mapUpdateResult != null, "Document not found after Map update");
            Map<String, Object> afterMapUpdate = mapUpdateResult.document();
            // This merge builds only the expected readback; it is never sent as an update.
            Map<String, Object> expectedMap = new LinkedHashMap<>(updatedDocument);
            expectedMap.putAll(mapFields);
            checkEquals("partial update stores null and replaces nested Map", expectedMap, payload(afterMapUpdate));

            // Full create-or-replace uses upsert, not update (NEW, revision 4).
            // The Map-only processingStage field is absent from this fresh Order and is removed.
            Order fullOrder = createOrder(runId, 4);
            Map<String, Object> fullDocument = MAPPER.convertValue(fullOrder, MAP_TYPE);
            OperationResponse<Void> upsertResponse = client.upsert(address, key, fullDocument);
            System.out.println("DIAGNOSTICS full upsert " + diagnosticsSummary(upsertResponse.diagnostics()));
            OperationResponse<DocumentResult> upsertReadResponse = client.read(address, key);
            System.out.println("DIAGNOSTICS read after upsert " + diagnosticsSummary(upsertReadResponse.diagnostics()));
            DocumentResult upsertResult = upsertReadResponse.result();
            check(upsertResult != null, "Document not found after upsert");
            checkEquals("upsert replaces the full document", fullDocument, payload(upsertResult.document()));

            // Scope by this run's partition and status; maxPageSize is not a total result limit.
            Set<String> matchedOrderIds = new LinkedHashSet<>();
            String token = null;
            int pages = 0;

            // Fetch each page once. Continuation tokens mean more pages, not retries.
            do {
                QueryRequest request = QueryRequest.builder().partitionKey(runId)
                        .expression("status = @status").parameters(Map.of("status", "PAID"))
                        .maxPageSize(2).continuationToken(token).build();
                QueryPage page = client.query(address, request);
                OperationDiagnostics diagnostics = page.diagnostics();
                System.out.println("DIAGNOSTICS query page=" + (pages + 1) + " " + diagnosticsSummary(diagnostics));
                List<Map<String, Object>> pageItems = page.items();
                List<String> pageOrderIds = new ArrayList<>();
                for (Map<String, Object> row : pageItems) {
                    Map<String, Object> queryPayload = payload(row);
                    String orderId = queryPayload.get("orderId") instanceof String id ? id : null;
                    check(expectedMatchingOrders.containsKey(orderId), "Query returned an unexpected order ID");
                    check(matchedOrderIds.add(orderId), "Query returned a duplicate order ID");
                    Order expectedOrder = expectedMatchingOrders.get(orderId);
                    Map<String, Object> expectedDocument = MAPPER.convertValue(expectedOrder, MAP_TYPE);
                    checkEquals("query vs PAID order", expectedDocument, queryPayload);
                    Order queried = MAPPER.convertValue(queryPayload, Order.class);
                    checkEquals("restored query POJO", expectedOrder, queried);
                    pageOrderIds.add(orderId);
                }
                token = page.continuationToken();
                int totalMatched = matchedOrderIds.size();
                System.out.println("QUERY page=" + (++pages) + " itemCount=" + pageItems.size()
                        + " orderIds=" + pageOrderIds + " nextTokenPresent=" + (token != null)
                        + " totalMatched=" + totalMatched);
                check(pages < 10 || token == null, "Query page budget exceeded");
            } while (token != null);

            check(matchedOrderIds.equals(expectedMatchingOrders.keySet()),
                    "Query matching ID set differs from the four expected PAID orders");
            System.out.println("PASS query totalMatched=" + matchedOrderIds.size() + " excluded=2 pages=" + pages);
        } finally {
            // Attempt every confirmed-created key, even when another deletion fails.
            RuntimeException cleanupFailure = null;
            for (int index = createdKeys.size() - 1; index >= 0; index--) {
                MulticloudDbKey createdKey = createdKeys.get(index);
                try {
                    OperationResponse<Void> deleteResponse = client.delete(address, createdKey);
                    System.out.println("DIAGNOSTICS delete " + createdKey.sortKey()
                            + " " + diagnosticsSummary(deleteResponse.diagnostics()));
                } catch (RuntimeException failure) {
                    if (cleanupFailure == null) {
                        cleanupFailure = failure;
                    } else {
                        cleanupFailure.addSuppressed(failure);
                    }
                }
            }
            if (cleanupFailure != null) {
                throw cleanupFailure;
            }
        }

        System.out.println("PASS delete");
    }

    // Everything below supports the walkthrough above; no separate helper classes are needed.

    static Order createOrder(String runId, int revision) throws JsonProcessingException {
        Map<String, Object> input = MAPPER.readValue(ORDER_JSON, MAP_TYPE);
        input.put("runId", runId);
        input.put("revision", revision);
        return MAPPER.convertValue(input, Order.class);
    }

    static MulticloudDbClientConfig clientConfig(ConfigLoader.AppConfig config, String provider, boolean entra) {
        check(!entra || provider.equals("cosmos"), "Entra authentication is only available for Cosmos");
        checkRequiredProperties(config, provider, entra);
        MulticloudDbClientConfig sdk = config.sdk();
        if (!entra) {
            return sdk;
        }

        // Remove the key AFTER file/JVM overrides are merged; never mutate the user's config.
        Map<String, String> connection = new LinkedHashMap<>(sdk.connection());
        connection.remove("key");
        return MulticloudDbClientConfig.builder()
                .provider(sdk.provider())
                .connection(connection)
                .auth(sdk.auth())
                .defaultOptions(sdk.defaultOptions())
                .nativeDiagnosticsEnabled(sdk.nativeDiagnosticsEnabled())
                .userAgentSuffix(sdk.userAgentSuffix())
                .changeFeed(sdk.changeFeed())
                .build();
    }

    private static void checkRequiredProperties(ConfigLoader.AppConfig config, String provider, boolean entra) {
        List<String> names = new ArrayList<>(List.of("multiclouddb.provider",
                "multiclouddb.database", "multiclouddb.collection", "multiclouddb.runPrefix"));
        names.addAll(provider.equals("cosmos")
                ? List.of("multiclouddb.connection.endpoint")
                : List.of("multiclouddb.connection.region"));
        if (provider.equals("cosmos") && !entra) {
            names.add("multiclouddb.connection.key");
        }

        // Check presence only. The SDK/service owns format and naming rules.
        for (String name : names) {
            String value = config.property(name);
            check(value != null && !value.isBlank(),
                    "Missing required property: " + name + ". Include the config directory on the runtime classpath.");
        }

        check(config.sdk().provider().id().equals(provider),
                "Config provider must match the cosmos/dynamo argument");
    }

    static Map<String, Object> payload(Map<String, Object> returned) {
        // Strip known root provider fields, never nested business fields or unexpected application data.
        Map<String, Object> result = new LinkedHashMap<>(returned);
        List.of("id", "partitionKey", "sortKey", "_rid", "_self", "_etag", "_attachments", "_ts")
                .forEach(result::remove);
        return result;
    }

    static boolean documentsEqual(Object expected, Object actual) {
        JsonNode expectedJson = MAPPER.valueToTree(expected);
        JsonNode actualJson = MAPPER.valueToTree(actual);

        // Numeric provider types may differ (Integer vs Long); compare values without rounding.
        // Arbitrary-precision values were explicitly mapped to strings and compare exactly as strings.
        return expectedJson.equals((left, right) ->
                left.isNumber() && right.isNumber()
                        ? left.decimalValue().compareTo(right.decimalValue())
                        : (left.equals(right) ? 0 : 1), actualJson);
    }

    private static void checkEquals(String label, Object expected, Object actual) {
        check(documentsEqual(expected, actual), label + ": expected=" + MAPPER.valueToTree(expected)
                + ", actual=" + MAPPER.valueToTree(actual));
        System.out.println("PASS " + label);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message); // Always active; no JVM -ea flag needed.
        }
    }

    static String diagnosticsSummary(OperationDiagnostics diagnostics) {
        if (diagnostics == null) {
            return "diagnostics=<unavailable>";
        }

        // Show the public fields, not native diagnostics or token contents.
        ResourceConsumption consumption = diagnostics.consumption();
        return "diagnostics{provider=" + (diagnostics.provider() == null ? null : diagnostics.provider().id())
                + ", operation=" + safeIdentifier(diagnostics.operation())
                + ", startTime=" + diagnostics.startTime()
                + ", endTime=" + diagnostics.endTime()
                + ", duration=" + diagnostics.duration()
                + ", outcome=" + diagnostics.outcome()
                + ", requestId=" + safeIdentifier(diagnostics.requestId())
                + ", statusCode=" + diagnostics.statusCode()
                + ", statusCodeDomain=" + diagnostics.statusCodeDomain()
                + ", consumption=" + (consumption == null ? "<unavailable>"
                        : consumption.amount() + " " + consumption.unit() + " coverage=" + consumption.coverage())
                + ", legacyRequestCharge=" + diagnostics.requestCharge()
                + ", itemCount=" + diagnostics.itemCount()
                + ", etagPresent=" + (diagnostics.etag() != null)
                + ", sessionTokenPresent=" + (diagnostics.sessionToken() != null) + "}";
    }

    private static String safeIdentifier(String value) {
        if (value == null) {
            return "<unavailable>";
        }
        return value.matches("[A-Za-z0-9._:-]{1,256}") ? value : "<redacted>";
    }

    static String safeFailureMessage(Throwable failure) {
        String detail = failure instanceof AssertionError ? failure.getMessage() : failure.getClass().getSimpleName();
        if (failure instanceof MulticloudDbException sdk) {
            detail += " category=" + sdk.error().category() + " statusCode=" + sdk.error().statusCode();
            detail += " " + diagnosticsSummary(sdk.diagnostics());
        }
        return "FAIL " + detail + "; cleanup/client-close failures=" + failure.getSuppressed().length
                + ". Inspect the printed document keys if writes were attempted. Native details suppressed.";
    }
}
