package org.example.apitests.support;

import io.qameta.allure.restassured.AllureRestAssured;
import io.restassured.RestAssured;
import io.restassured.builder.RequestSpecBuilder;
import io.restassured.builder.ResponseSpecBuilder;
import io.restassured.common.config.NumberReturnType;
import io.restassured.config.JsonConfig;
import io.restassured.config.LogConfig;
import io.restassured.config.ObjectMapperConfig;
import io.restassured.config.RestAssuredConfig;
import io.restassured.filter.log.LogDetail;
import io.restassured.http.ContentType;
import io.restassured.mapper.ObjectMapperType;
import io.restassured.specification.RequestSpecification;
import io.restassured.specification.ResponseSpecification;
import org.example.apitests.support.Users.User;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.blankOrNullString;
import static org.hamcrest.Matchers.startsWith;

/**
 * Request and response specifications shared by all tests.
 * <ul>
 *     <li>JSON numbers are read as {@link java.math.BigDecimal} so money compares exactly
 *     ({@code body("total", equalTo(new BigDecimal("37.50")))}).</li>
 *     <li>Bodies are (de)serialised with Jackson 3 into the records in {@code org.example.apitests.model}.</li>
 *     <li>Every request/response is attached to the Allure report; the console only gets them when a
 *     REST Assured validation fails.</li>
 * </ul>
 */
public final class Specs {

    public static final String PROBLEM_JSON = "application/problem+json";
    public static final String PROBLEM_BASE = "https://api.example.org/problems/";

    /** Strict on unknown properties, so a new response field shows up as a test failure (contract drift). */
    public static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private static final RestAssuredConfig CONFIG = RestAssuredConfig.config()
            .jsonConfig(JsonConfig.jsonConfig().numberReturnType(NumberReturnType.BIG_DECIMAL))
            .objectMapperConfig(ObjectMapperConfig.objectMapperConfig()
                    .defaultObjectMapperType(ObjectMapperType.JACKSON_3)
                    .jackson3ObjectMapperFactory((type, charset) -> JSON))
            .logConfig(LogConfig.logConfig()
                    .enableLoggingOfRequestAndResponseIfValidationFails(LogDetail.ALL)
                    .enablePrettyPrinting(true));

    private Specs() {
    }

    /** Base request: API base URI, JSON in/out, Allure attachments, log on validation failure. */
    public static RequestSpecification base() {
        return new RequestSpecBuilder()
                .setBaseUri(TestConfig.baseUrl())
                .setConfig(CONFIG)
                .setContentType(ContentType.JSON)
                .setAccept("application/json, application/problem+json")
                .addFilter(new AllureRestAssured())
                .build();
    }

    public static RequestSpecification asAdmin() {
        return as(Users.ADMIN);
    }

    public static RequestSpecification asAlice() {
        return as(Users.ALICE);
    }

    public static RequestSpecification anonymous() {
        return RestAssured.given(base());
    }

    public static RequestSpecification as(User user) {
        return as(user.username(), user.password());
    }

    public static RequestSpecification as(String username, String password) {
        return RestAssured.given(base()).auth().preemptive().basic(username, password);
    }

    /** Successful JSON response with the given status. */
    public static ResponseSpecification success(int status) {
        return new ResponseSpecBuilder()
                .expectStatusCode(status)
                .expectContentType(ContentType.JSON)
                .build();
    }

    /**
     * RFC 9457 problem detail produced by orders-api's GlobalExceptionHandler.
     *
     * @param type     the last segment of the problem type URI, e.g. {@code not-found}
     * @param instance the request path the problem refers to
     */
    public static ResponseSpecification problem(int status, String type, String title, String instance) {
        return new ResponseSpecBuilder()
                .addResponseSpecification(problem(status))
                .expectBody("type", equalTo(PROBLEM_BASE + type))
                .expectBody("title", equalTo(title))
                .expectBody("instance", equalTo(instance))
                .build();
    }

    public static ResponseSpecification unauthorized(String instance) {
        return new ResponseSpecBuilder()
                .addResponseSpecification(problem(401, "unauthorized", "Unauthorized", instance))
                .expectHeader("WWW-Authenticate", startsWith("Basic"))
                .build();
    }

    public static ResponseSpecification forbidden(String instance) {
        return problem(403, "forbidden", "Forbidden", instance);
    }

    public static ResponseSpecification notFound(String instance) {
        return problem(404, "not-found", "Resource not found", instance);
    }

    /** 400 from Bean Validation; the body also carries an {@code errors} list of {field, message}. */
    public static ResponseSpecification validationError(String instance) {
        return problem(400, "validation-error", "Validation failed", instance);
    }

    /** Any problem detail with the given status (including the ones Spring MVC builds itself). */
    public static ResponseSpecification problem(int status) {
        return new ResponseSpecBuilder()
                .expectStatusCode(status)
                .expectHeader("Content-Type", startsWith(PROBLEM_JSON))
                .expectBody("status", equalTo(status))
                .expectBody("title", not(blankOrNullString()))
                .expectBody("detail", not(blankOrNullString()))
                .build();
    }
}
