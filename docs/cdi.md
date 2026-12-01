# CDI 4.1

[Jakarta CDI 4.1](https://jakarta.ee/specifications/cdi/4.1/) is the CDI release that ships with
Jakarta EE 11. It is a minor release on top of CDI 4.0, focused on two new APIs:

* **`ELAwareBeanManager`** — the Unified EL integration (`getELResolver()` and `wrapExpressionFactory()`)
  moved off `BeanManager` into a new interface, shipped in the supplemental artifact
  `jakarta.enterprise:jakarta.enterprise.cdi-el-api`. The old `BeanManager` methods are
  `@Deprecated(since = "4.1", forRemoval = true)` and will be removed in CDI 5.0.
* **`Invoker`** — a new `jakarta.enterprise.invoke` package that lets CDI-based frameworks invoke
  application bean methods indirectly, without reflection, with optional container lookup of the
  target instance and arguments.

See also the official [What's new in CDI 4.1?](https://jakartaee.github.io/cdi/2024/02/27/whats-new-in-cdi41.html)
announcement.

## ELAwareBeanManager

`jakarta.enterprise.inject.spi.el.ELAwareBeanManager` is a `BeanManager` view for EL integration.
It exposes two methods:

* `getELResolver()` — returns a `jakarta.el.ELResolver` that resolves CDI beans **by EL name**
  (e.g. the `elGreeter` in `#{elGreeter.hello(...)}`). It does not invoke methods itself; method
  invocation is handled by the `BeanELResolver` in the surrounding EL resolver chain.
* `wrapExpressionFactory(ExpressionFactory)` — wraps an EL `ExpressionFactory` so that expressions
  it creates manage the lifecycle of `@Dependent` beans resolved during evaluation correctly.

The typical usage in a standalone EL environment: register the CDI resolver in an `ELManager`,
wrap the factory, then create and invoke a `MethodExpression`:

```java
@ApplicationScoped
public class ElCaller {

    @Inject
    ELAwareBeanManager beanManager;

    public String sayHello() {
        ELManager elManager = new ELManager();
        elManager.addELResolver(beanManager.getELResolver());
        ELContext context = elManager.getELContext();
        ExpressionFactory factory = beanManager.wrapExpressionFactory(ExpressionFactory.newInstance());
        MethodExpression hello = factory.createMethodExpression(
                context, "#{elGreeter.hello('ELAwareBeanManager')}", String.class, new Class[]{String.class});
        return (String) hello.invoke(context, new Object[]{});
    }
}
```

The target is a plain `@Named` bean:

```java
@ApplicationScoped
@Named("elGreeter")
public class ElGreeter {

    public String hello(String name) {
        return "Hello " + name;
    }
}
```

The full example lives in the `cdi` module (`com.example.el`), verified by `ElAwareBeanManagerIT`.

### What the specs guarantee

The Jakarta EE 11 Platform specification (§13.11.1 and §13.11.2.2) only requires the CDI resolver to
resolve beans **by EL name** — `getValue` with a null base. Nothing requires it to implement
`invoke()`, and `jakarta.el.ELResolver.invoke()` has a default implementation that returns `null`.
Weld's `WeldELResolver` does not override it, so calling the resolver directly:

```java
// BROKEN: silently returns null — the CDI resolver only resolves names
beanManager.getELResolver().invoke(context, elGreeter, "hello",
        new Class[]{String.class}, new String[]{"ELAwareBeanManager"});
```

never reaches a method invocation. The invocation works only through the full EL composite:
`ELManager.getELContext()` builds a `CompositeELResolver` that ends in a `BeanELResolver`. The CDI
resolver resolves the name `elGreeter` (null base), then the composite dispatches the trailing
`.hello(...)` call down the chain until `BeanELResolver.invoke()` reflectively invokes the method on
the resolved instance. CDI resolves the *name*; `BeanELResolver` performs the *invocation*.

### `@Dependent` lifecycle

`wrapExpressionFactory` is required for correct `@Dependent` semantics (Platform spec §13.4.1.3):
a dependent bean resolved during an EL evaluation must be created at most once, reused for every
appearance of its name, and destroyed when the evaluation completes. Weld enforces this through the
expressions created by the wrapped factory. Without the wrapper, a `@Dependent` instance is released
inside the name lookup — before the method is ever invoked.

### Passing arguments

There are three consistent forms; the mistake is mixing them:

* **No parentheses + `invoke()` parameters**: `#{elGreeter.hello}` created with
  `new Class[]{String.class}`, then `invoke(context, new Object[]{"ELAwareBeanManager"})`.
* **A literal argument** (used above): `#{elGreeter.hello('ELAwareBeanManager')}`, then
  `invoke(context, new Object[]{})`.
* **A defined identifier**: `elManager.defineBean("name", "ELAwareBeanManager")` (or a variable
  binding), then `#{elGreeter.hello(name)}` — the `invoke()` parameters are ignored in this form.

An argument written inside `#{...(...)}` is itself an EL expression that must resolve — undeclared
identifiers do **not** become positional parameters. Writing `#{elGreeter.hello(name)}` with an
undefined `name` while relying on `invoke()` parameters throws
`PropertyNotFoundException: ELResolver cannot handle a null base Object with identifier 'name'`.

Sources: [Jakarta EE 11 Platform spec](https://jakarta.ee/specifications/platform/11/jakarta-platform-spec-11.0.html)
§13.11 and §13.4.1.3, [EL 6.0 spec](https://jakarta.ee/specifications/expression-language/6.0/jakarta-expression-language-spec-6.0.html)
§1.5.4 and §1.6, the [CDI 4.1 `ELAwareBeanManager` javadoc](https://github.com/jakartaee/cdi/blob/4.1.0/el/src/main/java/jakarta/enterprise/inject/spi/el/ELAwareBeanManager.java),
and Weld's [`WeldELResolver` / `WeldMethodExpression`](https://github.com/weld/core/blob/6.0.4.Final/modules/web/src/main/java/org/jboss/weld/module/web/el/) sources.

## Invoker

`jakarta.enterprise.invoke.Invoker<T, R>` represents an indirect invocation of one method of a bean:
`invoker.invoke(instance, arguments)` calls the target method on the given bean instance and returns
its result. An `Invoker` is obtained from an `InvokerBuilder`, which can add container lookups on top
of a plain invocation:

* `withInstanceLookup()` — the instance passed to `invoke()` is ignored and the target bean is looked
  up from the CDI container instead (pass `null`).
* `withArgumentLookup(int position)` — the argument at the given position is looked up from the
  container as well.

Invokers are an **extension SPI**: they are created during bean discovery, either through
`ProcessManagedBean.createInvoker(AnnotatedMethod)` in a portable extension, or through
`InvokerFactory.createInvoker(BeanInfo, MethodInfo)` in a build compatible extension. The API is
designed for CDI-based frameworks that need to call application methods; application code normally
invokes its own methods directly.

The following portable extension builds an invoker for `Greeter.hello()` with instance lookup, and
exposes it as an injectable bean:

```java
@ApplicationScoped
public class Greeter {

    public String hello(String name) {
        return "Hello " + name;
    }
}
```

```java
public class GreeterInvokerExtension implements Extension {

    private Invoker<Greeter, String> invoker;

    @SuppressWarnings("unchecked")
    void createInvoker(@Observes ProcessManagedBean<Greeter> event) {
        AnnotatedMethod<? super Greeter> hello = event.getAnnotatedBeanClass().getMethods().stream()
                .filter(method -> method.getJavaMember().getName().equals("hello"))
                .findFirst()
                .orElseThrow();
        // createInvoker() returns Invoker<Greeter, ?>; the return type is known here
        invoker = (Invoker<Greeter, String>) event.createInvoker(hello).withInstanceLookup().build();
    }

    void registerInvoker(@Observes AfterBeanDiscovery event) {
        event.addBean()
                .types(new TypeLiteral<Invoker<Greeter, String>>() {
                }.getType())
                .scope(ApplicationScoped.class)
                .createWith(context -> invoker);
    }
}
```

Like any portable extension, it is registered in `META-INF/services/jakarta.enterprise.inject.spi.Extension`.
Application code (or a test) can then inject the invoker and use it — `null` stands for the instance
because the builder enabled instance lookup:

```java
@Inject
Invoker<Greeter, String> invoker;

public String call() throws Exception {
    return invoker.invoke(null, new Object[]{"CDI 4.1 Invoker"}); // "Hello CDI 4.1 Invoker"
}
```

The full example lives in the `cdi` module (`com.example.invoker`), verified by `InvokerIT`, which
registers the extension with ShrinkWrap's `addAsServiceProvider(Extension.class, GreeterInvokerExtension.class)`.