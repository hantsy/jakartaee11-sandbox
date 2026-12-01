package com.example.el;

import jakarta.el.ELContext;
import jakarta.el.ELManager;
import jakarta.el.ExpressionFactory;
import jakarta.el.MethodExpression;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.spi.el.ELAwareBeanManager;
import jakarta.inject.Inject;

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
