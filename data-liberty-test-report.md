# OpenLiberty Test Report — `data` module

**Project:** [hantsy/jakartaee11-sandbox](https://github.com/hantsy/jakartaee11-sandbox) — branch `verify/persistence-eclipselink-override`
**Module:** `data` — *Jakarta EE 11 Sandbox: Jakarta Data 1.0 Examples*
**Date:** 2026-12-04
**Result:** ✅ **7/7 integration tests pass on OpenLiberty 26.0.0.11-beta** (Jakarta EE 11 feature set) — with the application code **unchanged**

---

## 1. Objective

Port the OpenLiberty test setup from
[D:hantsylabs\jakartaee11-starter-boilerplate](https://github.com/hantsy/jakartaee11-starter-boilerplate)
into the Jakarta EE 11 sandbox as an `arq-liberty-managed` profile, then run the existing
`data` integration tests against OpenLiberty.

**No application code was modified.** The only changes are the Maven profile and the
OpenLiberty test configuration files.

## 2. What was ported

### 2.1 `pom.xml` — new `arq-liberty-managed` profile (+139 lines)

| Item | Value |
|---|---|
| Profile id | `arq-liberty-managed` |
| OpenLiberty runtime | `io.openliberty.beta:openliberty-runtime:26.0.0.11-beta` (unpacked to `target/wlp`) |
| Arquillian adapter | `io.openliberty.arquillian:arquillian-liberty-managed-jakarta:3.0.0` |
| Arquillian support feature | `arquillian-liberty-support-jakarta:3.0.0:feature` → `target/wlp/usr` |
| Derby for the test datasource | `org.apache.derby:derby:10.14.2.0` → `target/wlp/usr/shared/resources` |
| Test client | Jersey 4.0.3 (`jersey-client`, `jersey-hk2`, `jersey-media-json-binding`) |
| Failsafe | `arquillian.launch=liberty-managed`, `java.util.logging.config.file=target/test-classes/logging.properties` |

### 2.2 `data/src/test/arq-liberty-managed/` — new test configuration

| File | Purpose |
|---|---|
| `arquillian.xml` | `liberty-managed` container qualifier — `wlpHome=target/wlp/`, `serverName=defaultServer`, `httpPort=9080`, Servlet 6.0 protocol |
| `server.xml` | OpenLiberty server config — `jakartaee-11.0` + `usr:arquillian-support-jakarta-3.0` features, `localConnector-1.0`, HTTP endpoint 9080/9443, Derby library `derbyJDBCLib`, `DefaultDataSource` (embedded Derby, `java:comp/DefaultDataSource`) |
| `logging.properties` | Console handler at FINEST for `io.openliberty.arquillian` |

The profile lists `src/test/resources` **before** `src/test/arq-liberty-managed`, so the
Liberty-specific `arquillian.xml` overrides the shared one (which serves the GlassFish and
WildFly qualifiers); `server.xml` is copied to `target/wlp/usr/servers/defaultServer`.

### 2.3 One fix that was required — CDI API version clash

The first run failed at **compile time**:

```
[ERROR] .../CdiStartupDataInitializer.java:[9,32] cannot find symbol
[ERROR]   symbol:   class Startup
[ERROR]   location: package jakarta.enterprise.event
```

Cause: `arquillian-liberty-managed-jakarta:3.0.0` pulls in `jakarta.enterprise:jakarta.enterprise.cdi-api:3.0.0`
(the CDI 3.0 API), which shadowed the CDI 4.1 API coming from `jakarta.jakartaee-api:11.0.0`.
`jakarta.enterprise.event.Startup` was added in CDI 4.0, so the 3.0 API jar hid it.

Fix — exclude the transitive CDI API from the adapter, so the Jakarta EE 11 API is used:

```xml
<dependency>
    <groupId>io.openliberty.arquillian</groupId>
    <artifactId>arquillian-liberty-managed-jakarta</artifactId>
    <version>${arquillian-liberty-jakarta.version}</version>
    <scope>test</scope>
    <exclusions>
        <!-- The adapter pulls in the CDI 3.0 API, which shadows the CDI 4.0 API
             coming from jakarta.jakartaee-api and hides @Observes Startup. -->
        <exclusion>
            <groupId>jakarta.enterprise</groupId>
            <artifactId>jakarta.enterprise.cdi-api</artifactId>
        </exclusion>
    </exclusions>
</dependency>
```

After the exclusion the compile classpath resolves `jakarta.enterprise.cdi-api:4.1.0`
(the same version the starter boilerplate ends up with) and the application code compiles
unchanged.

## 3. Environment

| Component | Version |
|---|---|
| OpenLiberty | 26.0.0.11-beta, feature `jakartaee-11.0` (Jakarta EE 11) |
| Arquillian Liberty adapter | 3.0.0 |
| Database | embedded Derby 10.14.2.0 (`java:comp/DefaultDataSource`) |
| JDK | 25.0.4.1 |
| Maven | 4.0.0-rc-7 |
| Tests | 7 Arquillian/JUnit 5 IT classes in `data/src/test/java/com/example/it` |

## 4. Command

```bash
mvn -B -pl data -am verify -Parq-liberty-managed "-Dfailsafe.failIfNoSpecifiedTests=false"
```

Use `mvn clean verify -Parq-liberty-managed` when the stale
`target/test-classes/arquillian.xml` from a previous profile run is still present.

## 5. Results — `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0` — **BUILD SUCCESS** (05:33 min)

| Integration test | Time | Result |
|---|---|---|
| `BloggerIT` | 73.17 s | ✅ pass |
| `BlogServiceIT` | 21.33 s | ✅ pass |
| `PostResourcesIT` | 22.72 s | ✅ pass |
| `RepositoryIT` | 15.17 s | ✅ pass |
| `RepositoryWithCdiInitializedDataInitializerIT` | 11.06 s | ✅ pass |
| `RepositoryWithCdiStartupDataInitializerIT` | 12.77 s | ✅ pass |
| `RepositoryWithEjbDataInitializerIT` | 46.65 s | ✅ pass |

The server log contains `SQLSyntaxErrorException: 'DROP TABLE' cannot be performed on 'POSTS'/'COMMENTS'
because it does not exist`. This is the expected noise of
`jakarta.persistence.schema-generation.database.action=drop-and-create` against a freshly created
Derby database — the tables are created right after the drop attempt. It does not affect the tests.

## 6. Cross-container status for the current (unmodified) code

| Container | Code state | Result |
|---|---|---|
| OpenLiberty 26.0.0.11-beta | as committed (`@Transactional` on the repository interfaces) | ✅ **7/7** |
| WildFly 42.0.0.Final | as committed | `BloggerIT` ✅ (single-test run) |
| GlassFish 8.0.5 | as committed | `BloggerIT` ❌ `IllegalStateException: Attempting to execute an operation on a closed EntityManager` |

OpenLiberty therefore behaves like WildFly (Hibernate) and not like GlassFish (JNoSQL): the
interface-level `@Transactional` does not break the returned `Page` there. See
[jakartaee/data#1649](https://github.com/jakartaee/data/issues/1649) and
[eclipse-ee4j/glassfish#25941](https://github.com/eclipse-ee4j/glassfish/issues/25941).

## 7. Files changed / added

| File | Change |
|---|---|
| `pom.xml` | +139 lines — the `arq-liberty-managed` profile and the four new properties |
| `data/src/test/arq-liberty-managed/arquillian.xml` | new |
| `data/src/test/arq-liberty-managed/server.xml` | new |
| `data/src/test/arq-liberty-managed/logging.properties` | new |

No application source file was touched.

## 8. Evidence

| Artifact | Path |
|---|---|
| Build log | `data/target/liberty-data-it.log` |
| Failsafe reports | `data/target/failsafe-reports/` |
| OpenLiberty server log | `data/target/wlp/usr/servers/defaultServer/logs/messages.log` |
| OpenLiberty runtime | `data/target/wlp/` |

Related: `data-transaction-test-report.md` (the earlier `@Transactional` placement matrix for
WildFly and GlassFish).
