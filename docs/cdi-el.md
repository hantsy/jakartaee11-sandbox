# CDI and Jakarta Expression Language

[Jakarta Expression Language 6.0](https://jakarta.ee/specifications/expression-language/6.0/) and
[Jakarta CDI 4.1](https://jakarta.ee/specifications/cdi/4.1/) meet at a small but easy-to-misuse API:
`jakarta.enterprise.inject.spi.el.ELAwareBeanManager`. It lets application code resolve a *named* CDI bean
inside an EL expression and invoke a method on it, e.g. `#{elGreeter.hello(...)}`.

CDI 4.1 moved the two EL integration methods off `BeanManager` and onto the new `ELAwareBeanManager`
interface, shipped in the supplemental artifact `jakarta.enterprise:jakarta.enterprise.cdi-el-api`. The old
`BeanManager.getELResolver()` / `BeanManager.wrapExpressionFactory()` are `@Deprecated(since = "4.1",
forRemoval = true)` and will be removed in CDI 5.0 ([CDI 4.1 `BeanManager` source][cdi-bm]).

This note explains the spec-supported pattern, what the specs actually guarantee, and why a tempting
shortcut — calling `ELResolver.invoke(...)` directly on the resolver returned by the container — silently
returns `null`.

## The correct pattern (standalone EL)

Inside a CDI-enabled application, build a standalone `ELManager`, register the CDI name resolver, wrap the
`ExpressionFactory`, then create and invoke a `MethodExpression`:

```java
@ApplicationScoped
public class ElCaller {

    @Inject
    ELAwareBeanManager beanManager;

    public String sayHello() {
        ELManager elManager = new ELManager();
        // CDI resolver resolves the bean *name* (getValue with a null base)
        elManager.addELResolver(beanManager.getELResolver());
        ELContext context = elManager.getELContext();

        // wrapExpressionFactory lets the container manage @Dependent lifecycle
        ExpressionFactory factory =
                beanManager.wrapExpressionFactory(ExpressionFactory.newInstance());

        // No arguments in the expression: they are supplied to invoke()
        MethodExpression hello = factory.createMethodExpression(
                context, "#{elGreeter.hello}", String.class, new Class[]{String.class});
        return (String) hello.invoke(context, new Object[]{"ELAwareBeanManager"});
    }
}
```

This works because of how the standard EL resolver chain is assembled. `ELManager.getELContext()` returns a
`StandardELContext`, whose `getELResolver()` builds a `CompositeELResolver` in this order
([EL 6.0 `StandardELContext` source][el-stdctx]):

1. a `BeanNameELResolver` for locally defined beans,
2. the custom resolvers added via `addELResolver` (here, the CDI resolver),
3. the collection/stream, `StaticFieldELResolver`, `MapELResolver`, `ResourceBundleELResolver`,
   `ListELResolver`, `ArrayELResolver`, `RecordELResolver`,
4. and finally a `BeanELResolver`.

Evaluating `#{elGreeter.hello}` is a two-step dispatch (EL 6.0 spec §1.5.4 and §1.6, [EL 6.0 spec][el-spec]):

* the identifier `elGreeter` is resolved with a **null base** — the CDI `ELResolver.getValue(ctx, null,
  "elGreeter")` returns the contextual instance (a client proxy);
* the trailing `.hello` method call is dispatched to `ELResolver.invoke(ctx, base, "hello", paramTypes,
  params)` — the CDI resolver does **not** handle this, so the composite continues down the chain until
  `BeanELResolver.invoke(...)` reflectively invokes the method on the proxy.

So the CDI resolver only ever resolves the *name*; the standard `BeanELResolver` performs the *invocation*.
That division of labor is the whole point.

### Supplying the argument

There are three correct ways to pass the argument. Each is self-contained — the mistake is combining an
in-expression argument with `invoke()` parameters (see [Pitfalls](#pitfalls)):

* **Arguments to `invoke()`** — use a method expression *without* parentheses (`#{elGreeter.hello}`) and pass
  the values to `MethodExpression.invoke(context, params)` (shown above).
* **A literal argument in the expression** — the simplest form; the value is written directly and `invoke()`
  takes no parameters:

```java
MethodExpression hello = factory.createMethodExpression(
        context, "#{elGreeter.hello('ELAwareBeanManager')}", String.class, new Class[]{String.class});
return (String) hello.invoke(context, new Object[]{});
```

* **A named argument in the expression** — if you write `#{elGreeter.hello(name)}`, then `name` is itself an EL
  identifier that must resolve. Define it first, and note that the `params` passed to `invoke()` are then
  **ignored**:

```java
elManager.defineBean("name", "ELAwareBeanManager"); // or setVariable("name", ...)
MethodExpression hello = factory.createMethodExpression(
        context, "#{elGreeter.hello(name)}", String.class, new Class[]{String.class});
return (String) hello.invoke(context, null); // params ignored: isParametersProvided() == true
```

`MethodExpression.invoke` explicitly documents: *"Any parameters passed to this method is ignored if
isLiteralText() or isParametersProvided() is true."* ([EL 6.0 `MethodExpression` source][el-me]). Mixing the
first and third forms — writing `#{elGreeter.hello(name)}` while relying on `invoke()` parameters and leaving
`name` undefined — is a common mistake; see [Pitfalls](#pitfalls).

## What the specs guarantee

### CDI 4.1 / Jakarta EE 11: the resolver resolves names, not methods

The `ELAwareBeanManager.getELResolver()` javadoc is precise: *"Returns a `jakarta.el.ELResolver` that resolves
beans by EL name."* ([CDI 4.1 `ELAwareBeanManager` source][cdi-elbm]). The normative requirement lives in the
Jakarta EE 11 Platform specification, §13.11.1 *"Bean name resolution in EL expressions"*
([EE 11 Platform spec][ee-platform]):

> The container must provide a Unified EL `ELResolver` to the servlet engine and Faces implementation that
> resolves bean names using the rules of name resolution ...
> * If a name used in an EL expression does not resolve to any bean, the `ELResolver` must return a null value.
> * Otherwise, if a name used in an EL expression resolves to exactly one bean, the `ELResolver` must return a
>   contextual instance of the bean ...

§13.11.2.2 *"Obtaining the `ELResolver`"* ties `getELResolver()` to exactly that name-resolution resolver.
**Nothing in the CDI or Platform spec requires this resolver to implement `invoke()`.** Its contract is
`getValue` with a null base. Method invocation is the job of the surrounding EL composite (i.e.
`BeanELResolver`), not of the CDI resolver.

### EL 6.0: `invoke()` default, `BeanELResolver`, and composite dispatch

* `ELResolver.invoke(...)` has a **default implementation that returns `null`** and does *not* set
  `propertyResolved`: *"A default implementation is provided that returns null so that existing classes that
  extend ELResolver can continue to function."* ([EL 6.0 `ELResolver` source][el-resolver]).
* `BeanELResolver.invoke(...)` handles a **non-null base**: it coerces the method name to `String`, selects a
  matching method, coerces the parameters, and invokes it, setting `propertyResolved = true`
  ([EL 6.0 `BeanELResolver` source][el-beanresolver]).
* `CompositeELResolver.invoke(...)` resets `propertyResolved = false`, then calls each component resolver's
  `invoke()` in order, stopping at the first one that sets `propertyResolved = true`; if none does, it returns
  `null` ([EL 6.0 `CompositeELResolver` source][el-composite]). This is the dispatch described in EL 6.0 spec
  §1.6 *"Operators `[]` and `.`"* ([EL 6.0 spec][el-spec]).

The consequence: a resolver that only resolves names (like Weld's) inherits the no-op `invoke()`. Calling
`invoke()` on it directly can never reach `BeanELResolver`, because there is no composite in between.

## Container-managed EL (Servlet / JSP / JSF)

In a web container you do **not** build an `ELManager` yourself. The container registers the CDI name resolver
into its own composite chain (which already ends in `BeanELResolver`) and wraps the `ExpressionFactory` for
you, so `#{elGreeter.hello('x')}` in a page just works.

* **GlassFish** — `org.glassfish.weld.WeldContextListener` (in `weld-integration.jar`) calls
  `jspApplicationContext.addELResolver(beanManager.getELResolver())`, registers
  `org.jboss.weld.module.web.el.WeldELContextListener`, and installs
  `beanManager.wrapExpressionFactory(jspApplicationContext.getExpressionFactory())` (verified by bytecode
  inspection of the local GlassFish 8.0.5 module).
* **WildFly** — `org.jboss.as.weld.webtier.jsp.WeldJspExpressionFactoryWrapper` does the same:
  `jspAppContext.addELResolver(elAwareBeanManager.getELResolver())`, adds `WeldELContextListener`, and returns
  `elAwareBeanManager.wrapExpressionFactory(expressionFactory)` ([WildFly source][wf-jsp]).
* **JSF (WildFly)** — `org.jboss.as.jsf.injection.weld.WeldApplication` adds an adjustable resolver that
  delegates to `ELAwareBeanManager.getELResolver()` into the Faces `Application` composite
  ([WildFly source][wf-jsf]).

The JSP composite order is fixed by the JSP API: `ImplicitObjectELResolver`, then the resolvers registered via
`JspApplicationContext.addELResolver` (the CDI resolver lands here), then `MapELResolver`, `ListELResolver`,
`ArrayELResolver`, **`BeanELResolver`**, `ScopedAttributeELResolver`
([JSP 4.0 `JspApplicationContext` source][jsp-appctx]). Again: CDI resolves the name, `BeanELResolver` invokes
the method.

## `wrapExpressionFactory` and the `@Dependent` lifecycle

`wrapExpressionFactory` is **required** for correct `@Dependent` semantics when a CDI bean is resolved through
EL. The Platform spec §13.4.1.3 *"Dependent pseudo-scope and Unified EL"* requires that, per evaluation, the
bean is *"instantiated at most once"*, *"reused for every appearance of the bean name"*, and *"destroyed when
the evaluation completes"* ([EE 11 Platform spec][ee-platform]). §13.11.2.3 says the wrapper factory is what
enforces those rules.

Weld implements this with `WeldExpressionFactory`, which wraps every created expression in
`WeldMethodExpression` / `WeldValueExpression`. Their `invoke`/`getValue` push a `CreationalContextCallable`
onto the `ELCreationalContextStack` before evaluating and release it afterwards
([Weld `WeldMethodExpression` source][weld-me]).

The subtlety is in `AbstractWeldELResolver.lookup(...)` for a `@Dependent` bean
([Weld source][weld-abstract]):

```java
boolean release = stack.isEmpty(); // clean up only if no expression scope is active
if (release) {
    stack.push(new CreationalContextCallable());
}
try {
    // create / reuse the dependent instance for this expression
    ...
} finally {
    if (release) {
        CreationalContextCallable callable = stack.pop();
        if (callable.exists()) {
            callable.get().release();
        }
    }
}
```

* **With** the wrapper, the stack is non-empty during base resolution, so `release == false`: the
  `@Dependent` instance is cached and kept alive until the whole method expression finishes, then destroyed
  once. Correct.
* **Without** the wrapper, the stack is empty during `getValue`, so `release == true`: the instance is created
  and **released immediately inside the name lookup** — before the method is ever invoked. For a `@Dependent`
  bean this breaks the invocation.

`ELCreationalContextStack.getCreationalContextStore(ELContext)` lazily attaches the store to *any* `ELContext`
([Weld source][weld-stack]), which is why the standalone `StandardELContext` pattern above works. (The example
bean `ElGreeter` is `@ApplicationScoped`, so it is unaffected — but the wrapper is still the correct, portable
habit.)

## Why the direct `invoke()` shortcut fails

The original example tried to skip the composite and invoke the method directly on the CDI resolver, passing
the injected proxy as a non-null base:

```java
// BROKEN: returns null on GlassFish (and, per the sources, on WildFly too)
beanManager.getELResolver().invoke(
        elManager.getELContext(), elGreeter, "hello",
        new Class[]{String.class}, new String[]{"ELAwareBeanManager"});
```

Bytecode inspection of the local GlassFish 8.0.5 `weld-osgi-bundle.jar` (Weld `6.0.4.Final`) confirms:

* `org.jboss.weld.module.web.el.WeldELResolver` extends `AbstractWeldELResolver` extends `jakarta.el.ELResolver`;
* neither class overrides `invoke()` (only `getValue`, `getType`, `setValue`, `isReadOnly`,
  `getCommonPropertyType`);
* `BeanManagerImpl.getELResolver()` returns that raw `WeldELResolver`
  ([Weld `BeanManagerImpl` source][weld-bm]).

So the call lands on the inherited `ELResolver.invoke()` default, which returns `null` without setting
`propertyResolved`. The `ELContext`'s composite (with its `BeanELResolver`) is never consulted, because the
call bypasses it.

### WildFly vs GlassFish

The premise that this shortcut "works on WildFly" is **not corroborated by the primary sources**:

* WildFly (both `master` and the `42.0.0.Final` tag) pins Weld `6.0.4.Final`
  ([WildFly `pom.xml`][wf-pom]) — the *same* Weld version GlassFish 8.0.5 ships.
* `AbstractWeldELResolver` / `WeldELResolver` do not override `invoke()` in any Weld release checked
  (5.1.7, 6.0.0, 6.0.4, 7.0.0) ([Weld source][weld-abstract]).
* WildFly does **not** wrap `BeanManager.getELResolver()` in a composite that adds `BeanELResolver`. Its JPA
  `ProxyBeanManager` merely forwards to the delegate ([WildFly source][wf-proxybm]), and its JSP/JSF
  integration adds the *raw* Weld resolver into the container's composite (see above) — it does not change what
  `BeanManager.getELResolver()` returns.

Therefore a direct `invoke()` on the raw resolver is a no-op on **both** servers. The real distinction is not
"GlassFish vs WildFly" but **"raw CDI resolver vs a composite chain that contains `BeanELResolver`."** Wherever
the evaluation goes through a composite — the standalone `StandardELContext`, or the container's JSP/JSF chain
— the method invocation succeeds; wherever it calls the raw CDI resolver's `invoke()` directly, it returns
`null`. If a WildFly run appeared to succeed, the evaluation must have gone through such a composite (or a
different code path), not through the raw resolver's `invoke()`.

## Pitfalls

* **Do not mix an in-expression identifier with `invoke()` parameters.** A pattern like
  `createMethodExpression(ctx, "#{elGreeter.hello(name)}", ...)` followed by
  `invoke(ctx, new Object[]{"ELAwareBeanManager"})` looks right but fails: because the argument is written in
  the expression, `isParametersProvided()` is `true`, the `invoke()` parameters are ignored, and `name` is
  evaluated as an identifier. If `name` is not a bean, variable, lambda argument, or imported field, Expressly
  throws `PropertyNotFoundException: ELResolver cannot handle a null base Object with identifier 'name'`. This
  was reproduced against Expressly 6.0.0 (the EL implementation shipped by both GlassFish and WildFly). Use one
  of the three consistent forms in [Supplying the argument](#supplying-the-argument) instead — a literal
  argument (`#{elGreeter.hello('ELAwareBeanManager')}`) is the simplest.
* **Undeclared identifiers do NOT become parameters.** In EL 6.0 an argument written inside `#{...(...)}` is a
  full expression/identifier that must resolve; there is no "undeclared identifier is treated as a positional
  parameter" rule. Positional parameters only come from `invoke()` when the expression has no parentheses
  (EL 6.0 spec §1.6, [EL 6.0 spec][el-spec]; [EL 6.0 `MethodExpression` source][el-me]).
* **Passing a client proxy as the base is fine — the resolver is the problem.** A CDI client proxy is a normal
  object and `BeanELResolver.invoke()` reflects on it happily. The shortcut fails because the *raw CDI
  resolver* has no `invoke()`, not because of the proxy.
* **`addELResolver` ordering matters.** Custom resolvers are consulted in registration order, *before* the
  standard `BeanELResolver` ([EL 6.0 `StandardELContext` source][el-stdctx]). Register the CDI resolver so it
  can resolve the name; do not expect it to also invoke methods.
* **`ELContext` is not thread-safe.** *"Because it stores state during expression evaluation, an `ELContext`
  object is not thread-safe ... never share an `ELContext` instance between two or more threads."*
  ([EL 6.0 `ELContext` source][el-ctx]). Build a context per evaluation/thread.
* **Prefer `ELAwareBeanManager` over the deprecated `BeanManager` EL methods** (removed in CDI 5.0)
  ([CDI 4.1 `BeanManager` source][cdi-bm]).

## Sources

* [Jakarta EE 11 Platform specification][ee-platform] — §13.11.1 (bean name resolution in EL), §13.11.2.2
  (`getELResolver`), §13.11.2.3 (`wrapExpressionFactory`), §13.4.1.3 (`@Dependent` and EL).
* [Jakarta Expression Language 6.0 specification][el-spec] — §1.5.4 (invoking method expressions), §1.6
  (operators `[]` and `.`, `invoke` dispatch).
* [CDI 4.1 `ELAwareBeanManager` source][cdi-elbm] and [CDI 4.1 `BeanManager` source][cdi-bm]
  (`jakartaee/cdi`, tag `4.1.0`; also the local `jakarta.enterprise.cdi-el-api-4.1.0-sources.jar`).
* EL 6.0 API sources (`jakartaee/expression-language`; also local `jakarta.el-api-6.0.1-sources.jar`):
  [`ELResolver`][el-resolver], [`BeanELResolver`][el-beanresolver], [`CompositeELResolver`][el-composite],
  [`StandardELContext`][el-stdctx], [`MethodExpression`][el-me], [`ELContext`][el-ctx].
* [JSP 4.0 `JspApplicationContext` source][jsp-appctx] (resolver chain order).
* Weld (`weld/core`, tag `6.0.4.Final`; also local `weld-web-6.0.3.Final-sources.jar` and GlassFish
  `weld-osgi-bundle.jar` bytecode): [`BeanManagerImpl`][weld-bm], [`AbstractWeldELResolver`][weld-abstract],
  [`WeldMethodExpression`][weld-me], [`ELCreationalContextStack`][weld-stack].
* WildFly (`wildfly/wildfly`): [`WeldJspExpressionFactoryWrapper`][wf-jsp], [`WeldApplication`][wf-jsf],
  [`ProxyBeanManager`][wf-proxybm], [`pom.xml` (Weld version)][wf-pom].
* [Expressly 6.0.0 sources][expressly] (`org.glassfish.expressly`, local `expressly-6.0.0-sources.jar`) —
  `AstIdentifier`, `AstValue`, `MethodExpressionImpl` used to reproduce the `name` identifier failure.

[ee-platform]: https://jakarta.ee/specifications/platform/11/jakarta-platform-spec-11.0.html
[el-spec]: https://jakarta.ee/specifications/expression-language/6.0/jakarta-expression-language-spec-6.0.html
[cdi-elbm]: https://github.com/jakartaee/cdi/blob/4.1.0/el/src/main/java/jakarta/enterprise/inject/spi/el/ELAwareBeanManager.java
[cdi-bm]: https://github.com/jakartaee/cdi/blob/4.1.0/api/src/main/java/jakarta/enterprise/inject/spi/BeanManager.java
[el-resolver]: https://github.com/jakartaee/expression-language/blob/master/api/src/main/java/jakarta/el/ELResolver.java
[el-beanresolver]: https://github.com/jakartaee/expression-language/blob/master/api/src/main/java/jakarta/el/BeanELResolver.java
[el-composite]: https://github.com/jakartaee/expression-language/blob/master/api/src/main/java/jakarta/el/CompositeELResolver.java
[el-stdctx]: https://github.com/jakartaee/expression-language/blob/master/api/src/main/java/jakarta/el/StandardELContext.java
[el-me]: https://github.com/jakartaee/expression-language/blob/master/api/src/main/java/jakarta/el/MethodExpression.java
[el-ctx]: https://github.com/jakartaee/expression-language/blob/master/api/src/main/java/jakarta/el/ELContext.java
[jsp-appctx]: https://github.com/jakartaee/pages/blob/master/api/src/main/java/jakarta/servlet/jsp/JspApplicationContext.java
[weld-bm]: https://github.com/weld/core/blob/6.0.4.Final/impl/src/main/java/org/jboss/weld/manager/BeanManagerImpl.java
[weld-abstract]: https://github.com/weld/core/blob/6.0.4.Final/modules/web/src/main/java/org/jboss/weld/module/web/el/AbstractWeldELResolver.java
[weld-me]: https://github.com/weld/core/blob/6.0.4.Final/modules/web/src/main/java/org/jboss/weld/module/web/el/WeldMethodExpression.java
[weld-stack]: https://github.com/weld/core/blob/6.0.4.Final/modules/web/src/main/java/org/jboss/weld/module/web/el/ELCreationalContextStack.java
[wf-jsp]: https://github.com/wildfly/wildfly/blob/main/weld/subsystem/src/main/java/org/jboss/as/weld/webtier/jsp/WeldJspExpressionFactoryWrapper.java
[wf-jsf]: https://github.com/wildfly/wildfly/blob/main/jsf/injection/src/main/java/org/jboss/as/jsf/injection/weld/WeldApplication.java
[wf-proxybm]: https://github.com/wildfly/wildfly/blob/main/jpa/subsystem/src/main/java/org/jboss/as/jpa/beanmanager/ProxyBeanManager.java
[wf-pom]: https://github.com/wildfly/wildfly/blob/42.0.0.Final/pom.xml
[expressly]: https://github.com/eclipse-ee4j/expressly