# Complex POJO serialization: live accounts

This is customer code for the Map-based public API in
[SDK main at `4f60e35`](https://github.com/microsoft/multiclouddb-sdk-for-java/commit/4f60e354b87d0dadb67f5eb27c577525d0e05572),
pinned on 2026-12-08. It demonstrates the SDK's partial `update` on Cosmos/Dynamo
and full create-or-replace via `upsert`; it does not implement its own update engine
or promise a new numeric contract.
Only synthetic orders are used. **The app is live-only and requires an explicit
provider and configured test target. Running it performs real database operations
without an additional confirmation flag. Building does not run the live app.**
By default, startup creates a unique per-run database/container or table in the configured account.
Use [`--existing`](#existing-fixture-no-provisioning) only with an explicitly approved,
pre-created fixture to skip all provisioning and leave its resources intact.
The Java sample removes its test documents; resource deletion is a **separate, manually
invoked script**, not automatic on app/debugger exit. See [resource cleanup](#delete-this-runs-resources-separate-script).

**App name:** Complex POJO Serialization. **Main class:**
[`com.multiclouddb.samples.serialization.ComplexPojoSample`](src/main/java/com/multiclouddb/samples/serialization/ComplexPojoSample.java).
The `public static void main(String[] args)` method is in
`src/main/java/com/multiclouddb/samples/serialization/ComplexPojoSample.java`.

## Team review: start with these three customer files

| Read in order | Review focus |
| --- | --- |
| [Order.java](src/main/java/com/multiclouddb/samples/serialization/Order.java) | What the application owns: nested POJOs and Java field types |
| [ComplexPojoSample.java](src/main/java/com/multiclouddb/samples/serialization/ComplexPojoSample.java) | Visible `ORDER_JSON` at the top, Jackson setup, direct mapping and SDK calls in `exercise`; small supporting methods in the same file |
| [ConfigLoader.java](src/main/java/com/multiclouddb/samples/ConfigLoader.java) | Existing shared properties loader used by the other samples |

Short walkthrough: configure your live test target, follow one original order into
`MAPPER.convertValue`, and compare its returned Map and restored POJO to the
original input. Follow `exercise` from top to bottom:
`create`, `read`/restore, selected POJO fields via partial `update`, direct field Map
via partial `update`, full `upsert`/read,
partition-scoped `query`/restore, and owned-key cleanup.
There are no deliberate error probes or separate helper classes. Every completed
SDK operation, including provisioning, cleanup and each query page, prints its
public diagnostics without native details or token contents.
`run` names the command argument `provider`; input creation, required-property checks
and comparisons are methods in the same file.
Jackson's tree comparison handles nested structure; a small numeric comparator
accepts equal values across provider integer types without rounding or tolerance.
BigInteger/BigDecimal POJO values are explicitly stored as strings and compared
as strings, preserving their digits and decimal scale.

The intent is a small review surface for the team's typical application workflow,
not a claim that review is complete, the API is approved for customer delivery,
or three-year compatibility has been proven. PR merge/release and human review
remain separate decisions.

## Find and edit the inputs

| File under `src/main/` | Purpose |
| --- | --- |
| `java/com/multiclouddb/samples/serialization/Order.java` | Mutable POJOs with getters/setters: order, customer/address, line items and enum |
| `java/com/multiclouddb/samples/serialization/ComplexPojoSample.java` | Edit the `ORDER_JSON` text block at the top; direct Jackson mapping and public SDK create/read/update/upsert/query/delete workflow |

The sample uses **six complex orders derived from one JSON input with Jackson (one run)**.
All are created before the first read, in the same UUID run partition.
`jackson-baseline` starts as `NEW` and returns to `NEW` after the CRUD walkthrough.
`jackson-paid`, `jackson-paid-2`, `jackson-paid-3` and `jackson-paid-4` have distinct
business order IDs and status `PAID`; `jackson-new` remains `NEW`.
The final filtered query must return exactly the four PAID orders, excluding both NEW orders.
The purpose is complex POJO mapping and public SDK CRUD/query. The order contains a nested
customer/address, `List<LineItem>`, string and nullable Maps, enum, nanosecond
`Instant`, `LocalDate`, null `note`/`giftMessage`, deliberately **absent** `coupon`,
an empty list, `long`, `BigInteger`, and `BigDecimal`. Baseline numeric values are
`12345`, `42`, and `125.50`; line-item prices are `50.25` and `25.00`.
`createOrder(runId, revision)` reads `ORDER_JSON`, sets the runtime run ID and
revision, and converts it to `Order`. The source JSON makes the nested input
easy to review; how a real application originally creates its POJO is not an SDK concern.
There are no SDK serializer interfaces/factories, scenario selectors or numeric-limit
probes. Two standard Jackson serializers on the visible mapper convert BigInteger
and BigDecimal values to strings, including nested item prices. This is an explicit
application storage choice required by the current SDK's narrower numeric inputs,
not automatic SDK coercion or extra shadow fields.

There is one hand-authored JSON input, not a separate expected-data file or
duplicate constructor literals. The live sample compares returned Maps and POJOs
with the corresponding original inputs.

## Build the exact SDK and sample (Windows PowerShell)

Install **JDK 17**, Maven 3.9+, and Git; set `JAVA_HOME` to that JDK and add their
executables to `PATH`. Start in this sample repository's root. The build downloads
dependencies, but needs no cloud credentials.

The pin is Microsoft SDK `main` as fetched on 2026-12-08:
`4f60e354b87d0dadb67f5eb27c577525d0e05572`. Later main commits are not followed
automatically. This is a source-built SNAPSHOT, not a released SDK.

```powershell
java -version
mvn -version
.\scripts\build-serialization-sample.ps1
```

The script checks out that SHA beneath `.local/sdk-4f60e354b87d0dadb67f5eb27c577525d0e05572`, refuses modified
or differently pinned source and local `.mvn/maven.config` overrides, and installs
the SDK into **`.local/m2-4f60e354b87d0dadb67f5eb27c577525d0e05572`**, not `~/.m2`.
Revision-specific directories leave any older SDK checkout/artifacts untouched;
the Git clone enables long paths for Windows.
It reads the actual versions from the pinned SDK POM:

| Artifact | Actual version |
| --- | --- |
| API, Cosmos provider, Dynamo provider | `0.1.0-beta.2-SNAPSHOT` |
| Spanner provider (existing samples' compilation/runtime dependency only) | `0.1.0-beta.1-SNAPSHOT` |
| Parent POM | `1-SNAPSHOT` |

It builds installed **JAR/POM artifacts**, compiles all samples,
and creates the executable fat JAR using the existing service-merging configuration.
It does not launch the live app. It checks SHA256 equality of SDK build JARs, installed JARs, and sample-resolved
JARs, plus installed flattened POMs. Evidence is written to
`target/serialization-build-evidence.txt`; the complete dependency mediation tree is
`target/serialization-dependencies.txt`. No SDK source/test directory is put on the
sample runtime classpath. Merely selecting a SNAPSHOT version without this preparation
does **not** establish provenance.

Hash verification uses .NET SHA-256 directly; the `Get-FileHash` PowerShell cmdlet
is not required. A Maven `BUILD SUCCESS` is not the final result: the script must
also complete its artifact verification and print `Built and checked offline`.

The build uses Cosmos **4.82.0**, AWS **2.34.0**, and the Jackson **2.18.9 BOM**
to match the pinned SDK's dependencies.
No SDK shading or relocation changes are made.

For subsequent edits to **sample code only**, rebuild with the same isolated repository:

```powershell
$sha = '4f60e354b87d0dadb67f5eb27c577525d0e05572'
$repo = Join-Path $PWD ".local\m2-$sha"
mvn "-Pserialization-pr" "-Dmaven.repo.local=$repo" clean package
if ($LASTEXITCODE -ne 0) { throw 'Sample build failed' }
```

Quote each PowerShell `"-Dname=value"` argument. Do not copy the repository's older
`0.2.0-SNAPSHOT` override example for this experiment. SDK modifications require a
separately reviewed pin and a fresh provenance build.

All samples now target this pinned SDK; the older released-SDK build mode is not
supported. Small customer-side Map-to-JSON conversions preserve the existing
applications' JSON interfaces. The change-feed samples call `cursor.toToken(...)`
and `ChangeFeedCursor.fromToken(...)` directly, with Jackson JSON callbacks visible
at each call site rather than hidden behind a helper. Each callback catches only
Jackson's checked `JsonProcessingException` and immediately rethrows it as
`UncheckedIOException`, because the SDK's `Function`/`BiFunction` callbacks cannot
declare checked exceptions. No error is swallowed or replaced with a default;
the SDK's existing callback-error normalization still applies.
**Change Feed and extended history are temporarily disabled on all providers in
this pin.** These sources still compile, but the capability gates prevent feed
execution and provisioning. Do not treat compilation or cursor serialization as
evidence of working feed delivery.
There are no alternate SDK source roots.
The `serialization-pr` profile is active by default, includes all samples and uses
`src/main/resources/serialization/logback.xml` as its root logging config
to suppress potentially sensitive native diagnostics. The other apps' default logging
configuration files remain external and can be selected explicitly at runtime.

## Run the live sample

First configure your test account using the Cosmos or DynamoDB instructions below.
Then run from the repository root (Cosmos example):

```powershell
$jar = 'target\multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar'
$main = 'com.multiclouddb.samples.serialization.ComplexPojoSample'
$cp = "$jar;src/main/resources"
java -cp $cp $main cosmos
$LASTEXITCODE
```

The app prints the generated `RESOURCE database=... collection=...` names before connecting,
test `PASS` statements, per-operation `DIAGNOSTICS` lines and errors. It does not dump POJOs,
Maps or runtime types. Inputs remain visible and editable in
`Order.java` and the `ORDER_JSON` text block in `ComplexPojoSample.java`.
There is no preview mode. Missing arguments fail with usage instead of connecting.
Use the terminal build and run commands above; no repository-provided IDE launch
configuration is required. Running the sample performs real database operations
and, unless `--existing` is selected, resource provisioning.
Let execution finish so `finally` can delete its documents;
forcibly stopping the process can leave them behind. In default provisioning mode,
the generated database/table remains until you run the separate cleanup script.
Existing fixtures must be retained; never use resource cleanup for `--existing`.

Personal VS Code F5 settings can be kept in `.vscode/`, which is Git-ignored.
The build still generates `.local/serialization-maven-settings.xml` for optional
local IDE imports using the pinned SDK profile and isolated Maven repository.
Local launch configurations should run the terminal build script before launching
the generated JAR; F5 starts the same live operations as the terminal command.
If stepping into SDK sources, update personal `sourcePaths` to the new
`.local/sdk-4f60e354b87d0dadb67f5eb27c577525d0e05572` checkout rather than the old pin.

`ComplexPojoSample.java` configures one Jackson `ObjectMapper` at the top of the
class: `JavaTimeModule` handles Java dates and ISO strings replace date timestamps.
`USE_BIG_DECIMAL_FOR_FLOATS` preserves input JSON decimals while constructing the
POJO; a `SimpleModule` uses Jackson's `ToStringSerializer` for BigInteger/BigDecimal
when mapping that POJO to the SDK document. Null fields retain Jackson's default
inclusion behavior. Mapping uses Jackson directly, beside the SDK calls:

```java
Map<String, Object> document = MAPPER.convertValue(original, MAP_TYPE);
client.create(address, key, document);
OperationResponse<DocumentResult> readResponse = client.read(address, key);
DocumentResult result = readResponse.result(); // null when the document is missing
OperationDiagnostics diagnostics = readResponse.diagnostics();
// After checking result and removing provider-owned fields:
Order restored = MAPPER.convertValue(payload, Order.class);
```

`MAP_TYPE` is a Jackson `TypeReference<Map<String, Object>>`, not an SDK type.
There is no custom `Codec`, `toDocument`, or `fromDocument` layer.

The pinned SDK accepts only exact `Integer`, `Long` and bounded finite `Double`
numeric document inputs. It rejects BigInteger/BigDecimal even when their values
are small. Rather than silently narrowing them, this sample keeps the POJO types
and stores `externalNumber`, `total`, and each `unitPrice` as strings (for example
`"42"` and `"125.50"`). Jackson restores them to the declared numeric POJO types
on read. The fixture's original decimal digits/scale survive this mapping.
These persisted fields are **not native numbers**: numeric range queries,
numeric sorting, arithmetic or aggregation require a separately designed
representation, such as bounded integer minor units. The sample queries only status.

Comparisons remain strict: there is no blanket stringify, floating-point tolerance
or automatic fallback. The comparator accepts equivalent Integer/Long values;
the explicitly serialized arbitrary-precision fields compare as exact strings.
Missing keys differ from explicit nulls.

## Live prerequisites and safety

**You choose the account, database prefix and collection name in properties.**
In the default provisioning mode the configured database name is a **prefix**, not the actual target:
each run uses `<configured-database>-pojo-<UUID>`. The same UUID makes its document
partition unique. Cosmos gets a dedicated database containing the configured container;
Dynamo gets the physical table `<configured-database>-pojo-<UUID>__<collection>`.
In that default mode the original configured database/table is not touched. Startup calls
`client.ensureDatabase(address.database())` followed by `client.ensureContainer(address)`.
Cosmos creates missing databases/containers; DynamoDB's database call is a no-op,
and its container call creates `<database>__<collection>` with on-demand billing
and waits for the table to become active. The SDK's ensure calls remain idempotent;
UUID naming provides isolation, not a create-only ownership guarantee.

With `--existing`, the configured database and collection instead identify the exact
approved fixture; see the fixture contract below. No ensure calls run in that mode.

Use disposable test accounts, not production data. **Java cleanup deletes only this run's
documents.** Resources remain even after a successful run or failed initialization.
The separate cleanup script deletes exactly one generated database/table after showing
its full resource ID and requiring confirmation; it never lists or deletes by prefix.
Never put unrelated data in these disposable resources. Provisioning can incur
ongoing resource charges; live calls also cost RU/request capacity and require networking/firewall
access. There is no unlimited polling or unscoped table scan, but SDK retries and
network timeouts can add latency/requests; this is not a hard monetary/time budget.

| Provider | Created schema | Java sample permissions |
| --- | --- | --- |
| Cosmos DB for NoSQL | Database + container, partition key path **`/partitionKey`**, normal `id` | Default key mode: account key authorized for creation and item CRUD/query; account metadata-write restrictions must permit provisioning. Explicit Entra mode has a provisioning limitation; see [Entra selection](#cosmos-entra-selection-manual-validation) |
| DynamoDB | Physical table **`<generated-database>__<collection>`**, String hash key **`partitionKey`**, String range key **`sortKey`**, `PAY_PER_REQUEST` | `dynamodb:DescribeTable`, `CreateTable`, `PutItem`, `UpdateItem`, `GetItem`, `DeleteItem`, and query permissions (`PartiQLSelect` for the translated query path) |

Initialization errors propagate immediately, before document writes. Resource creation
uses the pinned SDK's provider defaults; it does not create cloud accounts or configure
custom throughput, indexes or networking.

The POJO sample uses the same **`ConfigLoader` and `.properties` format as the other
samples**, with no separate settings class or `MCDB_*` environment mapping.
Filled `src/main/resources/serialization-*-cloud.properties` files are gitignored
and excluded from the packaged JAR. Put `src/main/resources` on the runtime
classpath **after the JAR** to load these files without packaging secrets.
Keeping the JAR first also preserves its safe logging configuration.
On Windows separate classpath entries with `;`; on Linux/macOS use `:`.
The shared loader no longer prints a successful configuration-load banner.
Never paste account keys into source, commands recorded in shell history, chat, logs,
or a JAR. Provider diagnostic logging is disabled in this profile. Errors print
exception type, SDK error category and status code, not native messages/causes that
could expose credentials. Diagnose access errors privately in your cloud tooling.

The sample checks for missing required properties and a provider/argument mismatch.
It does not impose its own name lengths, character restrictions, endpoint syntax or
region format rules; the SDK/provider validates those. Choose short database prefixes
and collection names using letters, digits, dot, underscore or hyphen so the cleanup
script can accept them. Allow space in provider name limits for `-pojo-` plus the
36-character UUID (and `__<collection>` for Dynamo). A fresh UUID is also appended to
`multiclouddb.runPrefix` on every run; queries are partition-scoped to that unique run.

## Cosmos live (PowerShell)

`cosmos` (or `cosmos key`) retains account-key authentication.
`cosmos entra` explicitly selects the SDK's `DefaultAzureCredential` path; see
[Entra selection](#cosmos-entra-selection-manual-validation) before attempting a run.
This option does not change the sample's provisioning/cleanup behavior.

To configure the target interactively, run in your current PowerShell terminal:

```powershell
.\scripts\configure-cosmos-sample.ps1
```

It asks for endpoint, database prefix, container, and a **hidden primary key**, with no
authentication selection menu. It writes:

```text
src/main/resources/serialization-cosmos-cloud.properties
```

This sits alongside the other sample configs. The committed
[`serialization-cosmos-cloud.properties.template`](src/main/resources/serialization-cosmos-cloud.properties.template)
shows the expected fields; you can also copy and fill it in locally:

```properties
multiclouddb.provider=cosmos
multiclouddb.connection.endpoint=https://YOUR-ACCOUNT.documents.azure.com/
multiclouddb.connection.key=YOUR-PRIMARY-KEY
multiclouddb.database=your-test-db
multiclouddb.collection=YOUR-CONTAINER
multiclouddb.runPrefix=pojo-test
```

The filled file contains a **plaintext primary key**. It is gitignored via
`*-cloud.properties` and explicitly excluded from the JAR. The script prints
the full path, not the contents. Gitignore is not encryption or an absolute
guarantee: never force-add, upload, share, or paste the filled file. Protect access
to your local checkout and backups. Only the empty template belongs in Git.
Paste using right-click or Shift+Insert if Ctrl+V does not work.
Use the primary key, not the connection string. Empty keys are rejected.
The script does **not** export credentials to environment variables, rebuild the
JAR, provision resources, or run tests. Existing properties are replaced only after
typing `YES`. Run the Java command below directly in future terminals; there is no
per-terminal configuration step.

**Already used the earlier JSON setup?** Migrate its values and key once:

```powershell
.\scripts\configure-cosmos-sample.ps1 -Load
```

If the properties file already exists, `-Load` leaves it unchanged and reports its
location; Java validates it before connecting. Otherwise it migrates
`.local/cosmos-sample.json`. A keyless old JSON prompts for the key once. The old
JSON is deliberately not deleted and may still contain a secret; remove that
specific file yourself after checking the new configuration.

**Rebuild once after pulling the shared-loader update** using the pinned build
script or the sample-only Maven command above. Later properties edits require
no rebuild. **`az login` is not needed** for primary-key authentication.
Run from the repository root:

```powershell
$jar = 'target\multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar'
$main = 'com.multiclouddb.samples.serialization.ComplexPojoSample'
$cp = "$jar;src/main/resources"
java -cp $cp $main cosmos
$LASTEXITCODE
```

To select another properties resource in that directory:

```powershell
java "-Dmulticlouddb.config=serialization-other-cloud.properties" `
    -cp $cp $main cosmos
```

`multiclouddb.config` is now a **classpath resource name**, just like the other apps,
not a filesystem path. The default name is `serialization-cosmos-cloud.properties`
for Cosmos and `serialization-dynamo-cloud.properties` for Dynamo. For a different
directory, add that directory after the JAR on the classpath.
The shared loader uses Java `.properties` escaping rules (ASCII/ISO-8859-1, no BOM;
use Unicode escapes for other characters). Existing files generated by the setup
script contain ASCII properties and can be reused without changes.

The shared loader supports `-Dmulticlouddb.*` property overrides. Do not pass keys
on the command line; keep them in the ignored properties file. The sample checks
the provider matches the command and requires the target, run prefix and connection
properties before creating a client. Missing configuration does not fall back to
emulator targets or legacy `MCDB_*` environment values.

Remove any old `MCDB_COSMOS_KEY` environment value if you used the previous setup:
`Remove-Item Env:MCDB_COSMOS_KEY -ErrorAction SilentlyContinue`. This does not erase
the primary key stored in either local config file.

### Cosmos Entra selection (manual validation)

**Prepare only until identity, account, permissions and resource scope have been
approved.** This is not a read-only sign-in check: executing the sample
attempts writes, queries and document deletes. Without `--existing` it also attempts
`ensureDatabase`/`ensureContainer`.
No live execution or identity selection is established by this sample change.

Use the same properties format with endpoint, database name (prefix only without `--existing`), collection and
run prefix. For a new Entra-only file omit `multiclouddb.connection.key`; the
key-prompting configuration script above is for key authentication, not Entra.
Keep configuration outside the JAR. Existing key files do not need to be edited:
when `entra` is explicitly selected the sample copies the final merged SDK config
and removes `connection.key`, including a key supplied by a JVM `-D` override.
It does not blank a global system property or modify the file, original config,
environment or other samples. The pinned SDK otherwise prefers any nonblank key.

After separate live approval, the invocation shape is:

```powershell
$jar = 'target\multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar'
$cp = "$jar;src\main\resources"
java -cp $cp com.multiclouddb.samples.serialization.ComplexPojoSample cosmos entra --existing
```

In personal, Git-ignored F5 launch settings use args `"cosmos entra --existing"`
with the approved fixture properties.
Existing `"cosmos"` launches remain key-based; Dynamo arguments are unchanged.
An unknown authentication mode or an authentication argument for Dynamo fails
before configuration loading/client creation. The `AUTH requested=...` line shows
the requested mode only, **not** proof that a credential was obtained or an
authenticated principal was identified.

`DefaultAzureCredential` chooses from its configured credential chain, which may
include environment credentials, managed identity or a developer login such as
Azure CLI. This sample does not force Azure CLI, choose a tenant/principal, print
tokens, perform login or fall back to an account key. Agree the intended identity
and ensure competing credential sources cannot select a different principal before
running. Authentication and Cosmos authorization are separate.

**Default provisioning remains a limitation for Entra validation.** Cosmos native
data-plane RBAC does not authorize database/container creation through the data
endpoint merely because item CRUD is allowed. Without `--existing`, this sample generates a fresh
UUID database and calls ensure before item operations, so Entra execution can stop
at provisioning even with valid credentials and item permissions. A successful
sign-in does not establish that the full walkthrough can run. Use the explicitly
selected existing-fixture mode below after a resource owner prepares and approves
the fixture. There is no automatic mode switch or account-key fallback.
No key retry, resource creation or live validation was performed for this change.

### Existing fixture (no provisioning)

Append `--existing` as the **last argument**:

```text
cosmos --existing
cosmos key --existing
cosmos entra --existing
dynamo --existing
```

Without this flag the old per-run resource provisioning behavior is unchanged.
With it, `multiclouddb.database` is the **exact existing database name**, not a
prefix, and `multiclouddb.collection` is the exact existing container name.
Supply them in the existing external properties file, or override only these
non-secret fields explicitly (after separate authorization to run):

```powershell
java "-Dmulticlouddb.database=APPROVED_EXISTING_DATABASE" `
     "-Dmulticlouddb.collection=APPROVED_EXISTING_CONTAINER" `
     "-Dmulticlouddb.runPrefix=pojo-auth" `
     -cp $cp com.multiclouddb.samples.serialization.ComplexPojoSample cosmos entra --existing
```

Connection endpoint/provider settings still come from the normal external config;
Entra mode still removes any merged account key. This flag does not discover,
create, repair or validate remote schema. A missing or incompatible fixture fails
the normal data operation; there is no ensure/provisioning fallback.

Fixture contract:

- Use a resource-owner-approved **isolated test fixture**, not production/shared
  business data. The fixture and authorization must exist before execution.
- Cosmos requires an ordinary, single partition key at **`/partitionKey`** and
  SDK-compatible `id` handling, with indexing that permits the status query.
  Custom/nested/hierarchical partition keys are not supported by this walkthrough.
- Dynamo uses an already-created table named **`<database>__<collection>`**,
  with String `partitionKey` hash key and String `sortKey` range key.
- Each run always generates a new UUID and appends it to `multiclouddb.runPrefix`.
  This unique value is the document partition key and query scope. The six
  document IDs/sort keys are `jackson-baseline`, `jackson-paid`, `jackson-paid-2`,
  `jackson-paid-3`, `jackson-paid-4` and `jackson-new`; their full
  identities are **UUID partition + ID**, not a globally fixed shared key.
  The partition and all six IDs are printed before any client/data operation.
- Input remains the visible synthetic `ORDER_JSON`. No fixture files or existing
  customer documents are read or imported as input. Reads, writes and query are
  confined to the generated partition and the six sample keys.

On the successful path: **6 creates + 4 reads + 2 partial updates + 1 upsert +
P query-page calls + 6 document deletes = 19 + P public data calls**.
With four matches and the requested maximum page size of two, at least two
pages are needed; empty/short pages may require more. The ten-page cap gives
**21-29 public data calls** for a successful run honoring that page-size bound.
Default provisioning mode adds two ensure calls (23-31 total); existing mode adds none.
There are **zero ensure/database/container creation or resource-deletion calls**.
Capability inspection is local; client setup, native SDK retries and metadata
requests can add network requests, so these counts are not a native request/cost
ceiling. Queries use page size 2 and a ten-page cap with no sample polling/retry.

Cleanup records keys only after their create returns successfully in this invocation.
If the first create fails/conflicts, nothing is deleted. If any later create fails,
only earlier confirmed-created keys are deleted. A finally loop attempts all owned
keys in reverse creation order, even if a delete fails; cleanup failures are rethrown
after the other attempts, with subsequent failures suppressed on the first.
Ambiguous failed creates are never blindly deleted. Existing documents in other
partitions are not selected for deletion.
Concurrent modification of this run's exact keys is outside the ownership model:
do not let other writers use the printed UUID partition.

**Never run the resource cleanup script for an existing-fixture run**, even if
the approved database name happens to match its UUID-name checks. The Java path
does not invoke that script or delete resources; success explicitly says existing
resources were retained. If interrupted, inspect only the printed partition/IDs
and remove documents you can establish this invocation created, never the fixture.

Identity selection, Cosmos data-plane RBAC, an approved fixture and permission for
these bounded operations/document cleanup remain live-run prerequisites.
This code path was checked offline only; its addition grants no cloud execution,
resource creation, identity acquisition or permission-changing authorization.

## DynamoDB live (PowerShell)

Copy the [Dynamo template](src/main/resources/serialization-dynamo-cloud.properties.template)
to `src/main/resources/serialization-dynamo-cloud.properties` and fill in the
region, database prefix, collection and run prefix:

```powershell
Copy-Item src/main/resources/serialization-dynamo-cloud.properties.template `
    src/main/resources/serialization-dynamo-cloud.properties
```

```properties
multiclouddb.provider=dynamo
multiclouddb.connection.region=us-east-1
multiclouddb.database=your-test-db
multiclouddb.collection=your-test-orders
multiclouddb.runPrefix=pojo-review
```

The SDK uses the AWS default credential chain. These commands use temporary
environment credentials exported from an already configured SSO profile, so the
Java sample does not need additional AWS SSO modules on its classpath. AWS CLI v2
is required for this option; an IAM role or securely injected temporary environment
credentials work too. No endpoint override or dummy credentials are installed.

```powershell
$jar = 'target\multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar'
$main = 'com.multiclouddb.samples.serialization.ComplexPojoSample'
$cp = "$jar;src/main/resources"
aws sso login --profile YOUR-TEST-PROFILE
if ($LASTEXITCODE -ne 0) { throw 'AWS login failed' }
$session = aws configure export-credentials --profile YOUR-TEST-PROFILE --format process | ConvertFrom-Json
if ($LASTEXITCODE -ne 0) { throw 'Credential export failed' }
$env:AWS_ACCESS_KEY_ID = $session.AccessKeyId
$env:AWS_SECRET_ACCESS_KEY = $session.SecretAccessKey
$env:AWS_SESSION_TOKEN = $session.SessionToken
$session = $null
# Physical table for this run: your-test-db-pojo-<UUID>__your-test-orders
try {
    java -cp $cp $main dynamo
    $result = $LASTEXITCODE
} finally {
    Remove-Item Env:AWS_ACCESS_KEY_ID, Env:AWS_SECRET_ACCESS_KEY, Env:AWS_SESSION_TOKEN -ErrorAction SilentlyContinue
}
$result
```

Do not echo `$session` or credential environment variables. Use a fresh terminal
for this example so temporary credentials do not overwrite another workflow's
environment.

## Read results and clean up

The sample calls the public SDK:
**capability check -> ensure database/container (omitted with `--existing`) -> create six orders -> read baseline by key -> partial POJO-field update -> read -> partial Map update -> read -> full upsert -> read -> query four PAID orders across pages -> attempt deletion of every confirmed-created document**.
It compares reads, queries and restored POJOs to the corresponding original inputs.
Successful checks print `PASS`; document values are included only in mismatch errors.

The sample mutates the restored POJO's status to `PAID`, revision to `2`, and note
to `"Paid via POJO"`, then serializes it. Only those three selected fields are sent
to `update()`; the full mapped POJO is used to check the returned state, not as the
update payload. `Order` and nested models remain mutable JavaBeans.

The second update builds a field Map directly: `note = null`, `revision = 3`,
`labels = {"channel": "direct-map"}` and a Map-only `processingStage = "ready"`.
This does not require a pre-read or restoring
a POJO. Readback proves that the null is stored, the old `labels.region` is gone,
and omitted top-level fields (including customer/items) survive. A local `putAll`
constructs only the expected comparison value; it is never sent as a full update.

**`update` is a shallow, atomic partial update, not full replacement or recursive
merge.** Cosmos/Dynamo support it; Spanner does not. This sample checks
`PARTIAL_UPDATE` before provisioning. Each call accepts 1-10 literal top-level
field names; nested Maps/Lists replace the entire supplied field. Dots/slashes
are not paths, null does not delete a field, reserved identity/metadata/TTL names
cannot be updated, and TTL options are not supported. An absent key fails with
`NOT_FOUND`; update does not create it. The SDK performs one native write with no
pre-read/read-merge. Do not send an entire Order as a partial update.

Full replacement is demonstrated separately by `upsert`, which creates or replaces
using a fresh order from the JSON input (`NEW`, revision `4`), followed by an exact
readback. The omitted Map-only `processingStage` field disappears, unlike omitted
fields in a partial update. This is **not** an existing-document-only replacement: upsert can create
a missing key.
Point reads use the `jackson-baseline` key and return only that order even though
six documents exist. The query sets `partitionKey` to this run's UUID partition
and sends `status = @status` with `status = PAID` to the SDK. It is not an
unconditional/container-wide query. There is no client-side status filter: any
unexpected business order ID, duplicate, changed payload or missing expected ID fails.
The final matching ID set must equal the four expected PAID order IDs;
both NEW orders and rows from other runs must be absent. Result order is not assumed.
Known root provider fields (`id`, keys, Cosmos metadata) are excluded from
POJO comparison; unexpected application fields still fail.

Point reads unwrap `client.read(...).result()`: the response is non-null, but its
result is null for a missing key. Calls keep their `OperationResponse` in visible
locals for debugging and print its diagnostics immediately. Write results
have no document body; verification uses a separate read.
Point reads call `client.read()` once, without waiting or retrying. Missing or stale
data fails the check immediately. The query block is directly in `exercise`, beside
the other SDK operations: it builds the request, calls `client.query()`, prints
diagnostics and follows continuation tokens up to ten pages without waiting or retrying.
`maxPageSize(2)` requests at most two results per page; **no `limit(2)` is set**,
because that would cap total query results rather than demonstrate pagination.
Do not assume exactly two pages. A short or empty page with a continuation token
still requires the next call; only a null token ends iteration.
Each `QUERY` line shows the page number, item count, known synthetic business
order IDs, `nextTokenPresent`, and cumulative `totalMatched`. It never prints the token
or full native payload. In the debugger, inspect the explicitly typed `QueryPage page`,
`pageItems`, `pageOrderIds`, `matchedOrderIds`, `expectedMatchingOrders` and `totalMatched`.
The final line reports four matches and two excluded documents only after set validation.
Missing results after token exhaustion fail that validation.
An unexpected operation error or failed comparison throws immediately.
The main workflow does not accumulate failures or continue after a mismatch.
Cleanup still attempts all confirmed-created keys and reports any cleanup failures afterward.

### Inspect the new diagnostics

The default walkthrough prints a `DIAGNOSTICS <step>` line after `ensureDatabase`,
`ensureContainer`, all six creates, every read/partial update, upsert, each query page
and every successful cleanup delete. The step label distinguishes repeated operations.
Existing-fixture mode omits the two provisioning calls and their diagnostics.
The SDK calls and response variables stay directly visible in `exercise`; only
the safe output formatting is shared in `diagnosticsSummary`.

```java
OperationResponse<Void> updateResponse = client.update(address, key, pojoFields);
OperationDiagnostics updateDiagnostics = updateResponse.diagnostics();
System.out.println("DIAGNOSTICS partial update from POJO " + diagnosticsSummary(updateDiagnostics));
```

In F5, inspect `readResponse`, `readDiagnostics`, `updateResponse`,
`updateDiagnostics`, or the query's `diagnostics` local. Terminal and F5 use the
same output; no native logging flag or extra database call is required.

| Output field | What the SDK reports |
| --- | --- |
| `provider`, `operation` | Provider identity and operation name |
| `startTime`, `endTime` | Wall-clock instants at the public SDK boundary; a system clock adjustment can make end precede start |
| `duration` | Monotonic elapsed duration for the public call, not `endTime - startTime` or a separate sample benchmark |
| `outcome` | Logical `SUCCESS`, `NOT_FOUND` for a missing read, or `FAILURE` for an exception |
| `requestId` | Provider-supplied correlation ID when available; the formatter rejects unsafe identifier characters |
| `statusCode`, `statusCodeDomain` | Native code together with its domain; HTTP and gRPC codes are not interchangeable. Null means unavailable, not an invented HTTP 200 |
| `consumption` | Observed amount, unit (`COSMOS_REQUEST_UNIT` / `DYNAMODB_CAPACITY_UNIT`) and coverage (`COMPLETE` / `PARTIAL` / `UNKNOWN`) of the public call including retries |
| `legacyRequestCharge` | Older compatibility accessor. Zero can mean unavailable; prefer `consumption` to distinguish missing data from measured zero |
| `itemCount` | Returned query-page item count; zero for point operations does not mean the read missed or the write changed nothing |
| `etagPresent`, `sessionTokenPresent` | Whether these values were returned; their raw contents are not printed |

Missing diagnostics or consumption prints `<unavailable>`. Other optional values
remain `null`; no values are fabricated. Consumption is resource usage, not money;
`PARTIAL`/`UNKNOWN` coverage must not be interpreted as the total cost of retries.
Management calls can have timing/outcome without native request IDs, status or
consumption. Fields vary by provider and operation; the sample shows the actual
available data rather than promising every field is populated.

`OperationResponse` supplies diagnostics for point/management calls;
`QueryPage.diagnostics()` supplies them for each page. An SDK exception exposes
`MulticloudDbException.diagnostics()`, which the existing top-level failure
formatter includes safely. No deliberate failing call is added. An actual missing
read is printed with `NOT_FOUND` before the existing sample assertion stops the
walkthrough.

Do not print the entire diagnostics object: its `toString()` can include raw ETags.
The sample never prints ETag/session/continuation-token contents, native diagnostics,
provider-detail maps or raw exception messages/causes. No live diagnostics values
are claimed by building the sample; run it only against your authorized test account
to observe your provider's actual data.

### Exit and document cleanup

Exit **0** means all executed checks passed. Exit **1** means at least one operation,
comparison, or cleanup failed. An exception or assertion failure stops the workflow's later
steps, so do not infer those steps ran from the overall command completing.

Each **confirmed successful create** appends its key to `createdKeys` inside one
`try/finally` scope. If the first create fails, nothing is deleted.
If a seed create or later operation fails, deletion is attempted for every
earlier confirmed key, never the failed create. The cleanup loop catches only
runtime failures to finish the remaining deletion attempts, then rethrows the
first cleanup failure with later ones suppressed; it does not silently ignore errors.
`PASS delete` means all owned SDK delete calls completed; the sample does not add a separate
post-delete polling loop.
If both the workflow and deletion fail, the deletion exception replaces the original
exception under normal Java `finally` semantics. The client is still closed by
`try-with-resources`.
A conflict or otherwise
unconfirmed create is never blindly deleted. Ambiguous writes, failed cleanup,
Ctrl+C, process termination, or machine loss can leave data. On a caught workflow
failure, the error output includes the selected database/collection, partition key and document keys
(`jackson-baseline`, `jackson-paid`, `jackson-paid-2`, `jackson-paid-3`,
`jackson-paid-4`, `jackson-new`). In the portal/your own tooling inspect only
those exact keys and delete documents you confirm belong to that run. If abrupt termination prevents
that error output, establish ownership from the document's run ID and synthetic
contents before deleting anything. Do not delete shared resources or delete by prefix.
For default provisioning runs only, the separate script below can remove the
entire disposable resource, including leftover documents, once you confirm it
belongs to that run. It must not be used for an existing fixture.

### Delete this run's resources (separate script)

**Default provisioning runs only. Never use this for `--existing` fixtures.**

The pinned public SDK has no database/container deletion API. Instead of adding native
SDK calls to the Java walkthrough, use
[`scripts/cleanup-serialization-sample.ps1`](scripts/cleanup-serialization-sample.ps1)
after the run. This is **manual**. It does not read or print your
properties file or primary key.

Copy the **full generated database name**, including `-pojo-<UUID>`, from the
`RESOURCE` output (not the prefix in properties). Each invocation deletes only one
exact resource. The script refuses bare prefixes and wildcards. It displays the
Azure resource ID or Dynamo table ARN so you can verify the account and target, then
requires typing `DELETE <exact-database-or-table-name>`. A name pattern is not proof
of ownership: stop if the displayed resource is not this run's disposable target.

For Cosmos, install Azure CLI and sign in to the subscription containing the account.
The Java primary key is **not** used by the cleanup script. Your Azure identity needs
permission to read and delete SQL databases in that account.

```powershell
az login
if ($LASTEXITCODE -ne 0) { throw 'Azure login failed' }
$database = 'COPY-FULL-GENERATED-DATABASE-NAME-FROM-RESOURCE-OUTPUT'
.\scripts\cleanup-serialization-sample.ps1 -Provider cosmos -Database $database `
    -Subscription 'YOUR-SUBSCRIPTION-ID' -ResourceGroup 'YOUR-RESOURCE-GROUP' `
    -CosmosAccount 'YOUR-ACCOUNT'
```

For Dynamo, install AWS CLI v2 and use the same test account/region as the Java run.
There is no Dynamo database resource; only the exact `<generated-database>__<collection>`
table is deleted. Cleanup needs `dynamodb:DescribeTable` and `dynamodb:DeleteTable`.
An explicit `-Profile` works after the temporary environment credentials above have
been cleared; omit it when intentionally using your current environment/role.

```powershell
$database = 'COPY-FULL-GENERATED-DATABASE-NAME-FROM-RESOURCE-OUTPUT'
.\scripts\cleanup-serialization-sample.ps1 -Provider dynamo -Database $database `
    -Collection 'your-test-orders' -Region 'us-east-1' -Profile 'YOUR-TEST-PROFILE'
```

Cosmos deletion includes all containers inside that generated database. Dynamo cleanup
waits for that one table to disappear using the CLI's bounded waiter. Lookup, permission,
deletion and waiter failures terminate the script; do not treat them as success.
Interrupted or ambiguous provisioning can still leave resources. Inspect the printed
target in the correct account before retrying cleanup. Previously created resources
without the run suffix are deliberately not accepted by this script.

## Failures

The workflow throws on an SDK error, mapping error or failed comparison.
Only `main` replaces the failure with a sanitized exception for console output.
For SDK failures it shows the category, nullable status code and safe public
diagnostics, not native messages, causes or provider details. Additional cleanup/client-close
failures are reported by count; inspect only the printed run-specific resource and document keys.

Sample assertion messages include the expected/actual synthetic values or the
missing property's name, never a configured credential. There is no failure counter
or sample-level retry of writes, point reads or queries. Only cleanup continues
after a failed deletion so the remaining owned keys are also attempted, then rethrows.
Query pagination only fetches the next page; it does not poll for data.
Deliberate error probes and full point-read document metadata demonstrations remain
outside this POJO walkthrough.

## Existing apps: migration and manual verification

The [Risk Platform](src/main/java/com/multiclouddb/samples/riskplatform/RiskPlatformApp.java)
is the existing customer-facing scenario, not replaced by a new demo framework.
Its `Models -> TenantManager -> SDK Map -> JSON HTTP/UI` path and the
[TODO app](src/main/java/com/multiclouddb/samples/todo/TodoApp.java) retain their
existing main-method startup behavior.

Direct migration corrections: reads and cursor lists unwrap `OperationResponse.result()`;
Map readbacks remain application JSON, cursor JSON
callbacks are customer-owned, `Models` no longer calls JsonNode the portable SDK
format, and shipped Cosmos configs/templates no longer pass the SDK-rejected
`connectionMode` setting. The profile now includes **only `static/**`** from the old
resource tree, restoring both apps' HTML without packaging account configs.

Compilation and artifact checks do not establish native provider behavior.
Use the optional emulator runbook below to exercise the migrated apps.

### Optional emulator smoke runbook (not executed here)

Use only a **disposable local emulator** that you deliberately started. The legacy
apps' `main` methods auto-provision and/or seed fixed demo targets; they **do not
inherit the POJO sample's owned-key cleanup safeguards**. Do not point these commands
at cloud accounts or shared production data. Account/permissions/cost approval
is still required before any later live experiment.

After running the pinned build script, keep the JAR first on the classpath; add
the shipped local configs externally, never rebuild with secrets in resources:

```powershell
$jar = 'target\multiclouddb-samples-1.0.0-SNAPSHOT-jar-with-dependencies.jar'
$cp = "$jar;src\main\resources"
# Verify the selected *-dynamo.properties endpoint is http://localhost:8000.
# Separate terminals; start your disposable DynamoDB Local instance first.
java "-Dmulticlouddb.config=todo-app-dynamo.properties" -cp $cp com.multiclouddb.samples.todo.TodoApp
java "-Drisk.config=risk-platform-dynamo.properties" -cp $cp com.multiclouddb.samples.riskplatform.RiskPlatformApp
```

In another terminal:

```powershell
$todo = 'http://localhost:8080/api/todos'
$id = 'smoke-' + [guid]::NewGuid().ToString()
$body = @{ id = $id; title = 'Synthetic smoke task' } | ConvertTo-Json
Invoke-RestMethod $todo -Method Post -ContentType 'application/json' -Body $body
Invoke-RestMethod "$todo/$id"
Invoke-RestMethod "$todo/$id" -Method Put -ContentType 'application/json' -Body '{"completed":true}'
Invoke-RestMethod $todo
Invoke-RestMethod "$todo/$id" -Method Delete
# Final GET should report HTTP 404. This deletes only the selected smoke item.
Invoke-RestMethod 'http://localhost:8090/api/tenants'
Invoke-RestMethod 'http://localhost:8090/api/dashboard?tenant=acme-capital'
```

Open the two UIs (`8080`, `8090`). In Risk Platform select the seeded tenant, inspect
portfolios/positions, and acknowledge an alert. Check that the alert's original
message/severity survive and open-alert count decreases. This is the customer
scenario to review; compilation alone does not establish it works natively.
Stop each foreground app with Ctrl+C. Do not use database/table-wide cleanup
against live targets; dispose of only your dedicated local emulator when finished.

Change Feed smoke is **blocked by the pinned SDK's capability gates on every
provider**, including emulators. The one-shot/watcher report that restriction
before their native container provisioning; extended-retention configuration is
rejected by the SDK. No live fallback or capability bypass is provided.
The [feed guide](README-change-feed.md) retains historical setup information, not
a runnable feed-validation procedure for this pin.

### Record friction, not automatic design decisions

| Observation | Current sample/application approach | Team/SDK follow-up to evaluate (not implemented or approved) |
| --- | --- | --- |
| Mapping/date/null/numeric policy is application-owned | Explicit Jackson settings, precision-preserving strings for BigInteger/BigDecimal, direct calls and exact comparisons | Stored string amounts are not native numbers; choose a different representation explicitly if numeric queries are needed |
| Cosmos/Dynamo `update` is partial; existing TODO edits and Risk alert acknowledgement still merge client-side then upsert | POJO sample sends only intended fields and checks omitted fields, nested replacement and stored null; existing apps retain cross-provider behavior, including Spanner | Existing apps' read/merge/upsert lost-update risk remains; migrating their edit semantics is separate work |
| Missing read has a null response result; writes can throw | Unwrap result, read once and fail if absent or mismatched; display category/status and safe exception diagnostics at the console boundary | All operation diagnostics show available public fields; native behavior still needs user-run verification |
| Existing app HTTP error policies are simplistic | TODO retains its category-bearing 500 and Risk its generic 500; no redesign of all handlers | Existing handlers may echo exception messages, and do not surface diagnostics. Harden before customer deployment; do not treat legacy app logs/HTTP as sanitized |
| Existing list methods consume one QueryPage; watcher/consumer failure policies are not a full resilient feed processor | Existing behavior retained; actual feed/thread behavior needs native verification | Review pagination, resumability, terminal cursors and error policy with realistic data |
| Native configuration and resources matter after compile succeeds | Remove rejected transport config; include static assets without credentials | Run actual local/native smoke and Windows checks before declaring apps migration-complete |

### Team review checklist

- Follow the visible JSON input into a POJO, through customer Map conversion and each public CRUD/query call, then compare the restored POJO with the original.
- Review required setup/boilerplate and failure-path code in the three linked files; note unclear ownership or surprising defaults.
- Inspect nested objects/lists/maps, enums, dates, and null versus missing. Numeric limits are outside this sample's scope; do not accept coercion as a hidden fix.
- Confirm partial `update` versus full create-or-replace `upsert`, including shallow nested replacement, null storage and the existing apps' read/merge concurrency limitations.
- Review missing/stale reads, immediate failure on errors, and exact-key cleanup.
- Record provider/runtime, pinned SHA, exact input, observed behavior, current workaround, and a separate proposed follow-up. Human review, live/Windows verification and release approval remain open.

## Evidence and limits

The terminal build compiles the samples and verifies installed/resolved SDK artifact
hashes. It does not include a serialization JUnit suite or run the live sample.
The sample itself retains its value comparisons, bounded pagination and
document-cleanup checks.

Build and artifact checks do **not access a Cosmos or Dynamo live account**.
Run against your own test targets to evaluate native provider behavior. This sample
does not establish a portable numeric-limit contract, and includes no SDK
implementation or product-policy changes.
