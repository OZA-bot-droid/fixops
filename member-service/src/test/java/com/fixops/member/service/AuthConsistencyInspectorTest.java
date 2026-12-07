package com.fixops.member.service;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.stream.Stream;

class AuthConsistencyInspectorTest {
    @TestFactory
    Stream<DynamicTest> classifications() {
        return AuthConsistencyCases.cases().entrySet().stream()
                .map(e -> DynamicTest.dynamicTest(e.getKey(), () -> e.getValue().run()));
    }
}
