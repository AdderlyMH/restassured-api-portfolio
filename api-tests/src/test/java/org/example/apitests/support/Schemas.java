package org.example.apitests.support;

import io.restassured.module.jsv.JsonSchemaValidator;

/** JSON Schemas (draft 2020-12) under src/test/resources/schemas. */
public final class Schemas {

    public static final String CUSTOMER = "schemas/customer.json";
    public static final String PRODUCT = "schemas/product.json";
    public static final String ORDER = "schemas/order.json";
    public static final String PAGE = "schemas/page.json";
    public static final String PROBLEM = "schemas/problem.json";

    private Schemas() {
    }

    public static JsonSchemaValidator matches(String schema) {
        return JsonSchemaValidator.matchesJsonSchemaInClasspath(schema);
    }
}
