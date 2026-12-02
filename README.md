# Jakarta EE 11 Sandbox
A playground of adopting Jakarta EE 11 new features


## Existing Issues

Several integration tests fail because of known upstream issues. None of them is caused by this repository, and each one is tracked upstream.

### Persistence on WildFly - HHH-20410

[HHH-20410: @EnumeratedValue type resolving failed](https://hibernate.atlassian.net/browse/HHH-20410)

The `persistence` module maps the `Gender` enum with `@EnumeratedValue` on a `String` field, see `persistence/src/main/java/com/example/employee/Gender.java`:

```java
public enum Gender {
    MALE("M"), FEMALE("F");

    @EnumeratedValue
    private final String symbol;

    Gender(String symbol) {
        this.symbol = symbol;
    }
}
```

WildFly rejects it while deploying the application:

```
org.hibernate.MappingException: @EnumeratedValue for EnumType.ORDINAL must be placed on a field whose type is byte, short, or int: com.example.employee.Gender.symbol
```

The upstream issue is closed, but the fix ships with **Hibernate 8.0.0.CR1**, which belongs to the Jakarta EE 12 generation. This project stays on the Jakarta EE 11 line (Hibernate 7.x), so the `persistence-wildfly` build keeps failing until WildFly moves to a Hibernate 8 based release.

Related reports: [glassfish#25779](https://github.com/eclipse-ee4j/glassfish/issues/25779) and [jakartaee/persistence#760](https://github.com/jakartaee/persistence/issues/760).

The GlassFish/EclipseLink side of the same problem is fixed: GlassFish 8.0.5 maps the enum to `EnumType.STRING` as Jakarta Persistence 3.2 requires, so the `persistence-glassfish` build passes and only the `persistence-wildfly` build is affected.

### Persistence on GlassFish - Java record as @Embeddable

`CustomerIT` fails on GlassFish 8.0.5 because EclipseLink mishandles record `@Embeddable` types ([glassfish#26341](https://github.com/eclipse-ee4j/glassfish/issues/26341), [eclipselink#2929](https://github.com/eclipse-ee4j/eclipselink/issues/2929); fix in [eclipselink#2930](https://github.com/eclipse-ee4j/eclipselink/pull/2930)).

### Data on GlassFish - closed EntityManager

[glassfish#25941: Jakarta Data @Query method with a PageRequest param Failed](https://github.com/eclipse-ee4j/glassfish/issues/25941)

The `data` module calls a Jakarta Data repository method that takes a `PageRequest`, then consumes the returned `Page` outside of the repository call, see `data/src/test/java/com/example/it/BloggerIT.java`:

```java
var allPosts = blogger.allPosts("%My%", PageRequest.ofPage(1, 10, true));
assertEquals(1, allPosts.totalElements());
```

GlassFish fails with:

```
java.lang.IllegalStateException: Attempting to execute an operation on a closed EntityManager.
        at org.eclipse.persistence.internal.jpa.EntityManagerImpl.verifyOpenWithSetRollbackOnly(EntityManagerImpl.java:2190)
        at org.eclipse.jnosql.jakartapersistence.mapping.core.PersistencePage.entities(PersistencePage.java:87)
```

The JNoSQL `PersistencePage` resolves the content and the total lazily, so both queries run after the container has already closed the transaction scoped `EntityManager`. The original `SELECT COUNT(this)` compilation failure was fixed in GlassFish 8.0.2 (JNoSQL 1.1.13 rewrites it to `SELECT COUNT(1)`), and `Blogger` now uses the alias free query form, but the closed `EntityManager` defect is still present in GlassFish 8.0.5.

Workaround: keep the repository call and the page access inside a single transaction.

Tracked upstream as [eclipse-jnosql/jnosql#786](https://github.com/eclipse-jnosql/jnosql/issues/786), with a fix in [eclipse-jnosql/jnosql-extensions#221](https://github.com/eclipse-jnosql/jnosql-extensions/pull/221).

## Resources
* [Introducing Jakarta Data in WildFly Preview](https://www.wildfly.org/news/2024/10/10/jakarta-data/)
* [A Developer's Guide for Jakarta EE 11](https://newsroom.eclipse.org/eclipse-newsletter/2024/july/developer%E2%80%99s-guide-jakarta-ee-11)
* [A summary of Jakarta Persistence 3.2](https://in.relation.to/2024/04/01/jakarta-persistence-3/)
* [What's new in CDI 4.1?](https://jakartaee.github.io/cdi/2024/02/27/whats-new-in-cdi41.html)
* [What's Jakarta Data](https://blog.payara.fish/what-is-jakarta-data)
* [Simplifying Persistence with Jakarta Data](https://www.infoq.com/articles/persist-with-jakartaee-data/)
* [A preview of Jakarta Data 1.0 (Part II)](https://in.relation.to/2024/04/18/jakarta-data-1/)
* [A preview of Jakarta Data 1.0 (Part I)](https://in.relation.to/2024/04/01/jakarta-data-1/)
