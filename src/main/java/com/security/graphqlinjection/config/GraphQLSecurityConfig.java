package com.security.graphqlinjection.config;

import graphql.analysis.MaxQueryComplexityInstrumentation;
import graphql.analysis.MaxQueryDepthInstrumentation;
import graphql.execution.instrumentation.Instrumentation;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Zastita GraphQL sloja od zloupotrebe:
 *  - MaxQueryDepthInstrumentation ogranicava dubinu upita i tako sprecava
 *    rekurzivne/ciklicne upite (User.posts -> Post.author -> User.posts ...).
 *  - MaxQueryComplexityInstrumentation ogranicava ukupan broj polja u upitu,
 *    sto ublazava i zloupotrebu aliasa/batchovanja (npr. stotine 'login' poziva
 *    u jednom zahtevu).
 */
@Configuration
public class GraphQLSecurityConfig {

    private static final int MAX_DEPTH = 7;
    private static final int MAX_COMPLEXITY = 200;

    @Bean
    public Instrumentation maxQueryDepthInstrumentation() {
        return new MaxQueryDepthInstrumentation(MAX_DEPTH);
    }

    @Bean
    public Instrumentation maxQueryComplexityInstrumentation() {
        return new MaxQueryComplexityInstrumentation(MAX_COMPLEXITY);
    }
}
