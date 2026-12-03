# Jakarta EE 11 Sandbox
A playground of adopting Jakarta EE 11 new features


## Existing Issues

Several integration tests fail because of known upstream issues. None of them is caused by this repository, and each one is tracked upstream.

- [HHH-20410](https://hibernate.atlassian.net/browse/HHH-20410) — `@EnumeratedValue` on a `String` fails on WildFly until Hibernate 8. Related: [glassfish#25779](https://github.com/eclipse-ee4j/glassfish/issues/25779), [jakartaee/persistence#760](https://github.com/jakartaee/persistence/issues/760). Fixed on GlassFish 8.0.5.
- [glassfish#26341](https://github.com/eclipse-ee4j/glassfish/issues/26341) — record `@Embeddable` types fail on GlassFish/EclipseLink (`CustomerIT`). Related: [eclipselink#2929](https://github.com/eclipse-ee4j/eclipselink/issues/2929), [eclipselink#3098](https://github.com/eclipse-ee4j/eclipselink/issues/3098). Fix: [eclipselink#2930](https://github.com/eclipse-ee4j/eclipselink/pull/2930).
- [glassfish#25941](https://github.com/eclipse-ee4j/glassfish/issues/25941) — Jakarta Data `Page` access hits a closed `EntityManager` on GlassFish. Related: [jnosql#786](https://github.com/eclipse-jnosql/jnosql/issues/786). Fix: [jnosql-extensions#221](https://github.com/eclipse-jnosql/jnosql-extensions/pull/221).

## Resources
* [Introducing Jakarta Data in WildFly Preview](https://www.wildfly.org/news/2024/10/10/jakarta-data/)
* [A Developer's Guide for Jakarta EE 11](https://newsroom.eclipse.org/eclipse-newsletter/2024/july/developer%E2%80%99s-guide-jakarta-ee-11)
* [A summary of Jakarta Persistence 3.2](https://in.relation.to/2024/04/01/jakarta-persistence-3/)
* [What's new in CDI 4.1?](https://jakartaee.github.io/cdi/2024/02/27/whats-new-in-cdi41.html)
* [What's Jakarta Data](https://blog.payara.fish/what-is-jakarta-data)
* [Simplifying Persistence with Jakarta Data](https://www.infoq.com/articles/persist-with-jakartaee-data/)
* [A preview of Jakarta Data 1.0 (Part II)](https://in.relation.to/2024/04/18/jakarta-data-1/)
* [A preview of Jakarta Data 1.0 (Part I)](https://in.relation.to/2024/04/01/jakarta-data-1/)
