package com.example.invoker;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class Greeter {

    public String hello(String name) {
        return "Hello " + name;
    }
}