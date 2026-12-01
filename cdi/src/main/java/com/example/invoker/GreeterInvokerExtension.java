package com.example.invoker;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.spi.AfterBeanDiscovery;
import jakarta.enterprise.inject.spi.AnnotatedMethod;
import jakarta.enterprise.inject.spi.Extension;
import jakarta.enterprise.inject.spi.ProcessManagedBean;
import jakarta.enterprise.invoke.Invoker;
import jakarta.enterprise.util.TypeLiteral;

public class GreeterInvokerExtension implements Extension {

    private Invoker<Greeter, String> invoker;

    @SuppressWarnings("unchecked")
    void createInvoker(@Observes ProcessManagedBean<Greeter> event) {
        AnnotatedMethod<? super Greeter> hello = event.getAnnotatedBeanClass().getMethods().stream()
                .filter(method -> method.getJavaMember().getName().equals("hello"))
                .findFirst()
                .orElseThrow();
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