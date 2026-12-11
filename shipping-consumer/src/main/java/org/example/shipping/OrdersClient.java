package org.example.shipping;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * The shipping service's client for orders-api: finds PAID orders, reads one, and marks it SHIPPED.
 * Plain {@link HttpClient} with HTTP Basic auth (the shipping user needs the ADMIN role in orders-api).
 * Responses are read as a tolerant reader: unknown properties are ignored.
 */
public class OrdersClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient http;
    private final JsonMapper mapper;
    private final String baseUrl;
    private final String authorization;

    public OrdersClient(String baseUrl, String username, String password) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.authorization = "Basic " + Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
        this.mapper = JsonMapper.builder()
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    /** {@code GET /orders?status=PAID&page=&size=}: the orders waiting to be shipped. */
    public OrderPage paidOrders(int page, int size) {
        HttpResponse<String> response = send(request("/orders?status=PAID&page=%d&size=%d".formatted(page, size))
                .GET().build());
        expectOk(response, -1);
        return read(response, OrderPage.class);
    }

    /** {@code GET /orders/{id}}; a 404 becomes {@link OrderNotFoundException}. */
    public Order order(long id) {
        HttpResponse<String> response = send(request("/orders/" + id).GET().build());
        expectOk(response, id);
        return read(response, Order.class);
    }

    /**
     * {@code PATCH /orders/{id}/status} with {@code {"status":"SHIPPED"}}; a 404 becomes
     * {@link OrderNotFoundException}, a 409 {@link ShippingConflictException} with the order's current status.
     */
    public Order markShipped(long id) {
        String body = mapper.writeValueAsString(Map.of("status", OrderStatus.SHIPPED));
        HttpResponse<String> response = send(request("/orders/" + id + "/status")
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build());
        expectOk(response, id);
        return read(response, Order.class);
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(TIMEOUT)
                .header("Authorization", authorization)
                .header("Accept", "application/json, application/problem+json");
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new OrdersApiException("%s %s failed: %s".formatted(request.method(), request.uri(), e), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OrdersApiException("%s %s interrupted".formatted(request.method(), request.uri()), e);
        }
    }

    private void expectOk(HttpResponse<String> response, long orderId) {
        int status = response.statusCode();
        if (status == 200) {
            return;
        }
        Problem problem = readProblem(response);
        String detail = problem.detail() != null ? problem.detail() : problem.title();
        switch (status) {
            case 404 -> throw new OrderNotFoundException(orderId, detail);
            case 409 -> throw new ShippingConflictException(orderId, problem.currentStatus(), detail);
            default -> throw new OrdersApiException(status, "%s %s returned %d: %s".formatted(
                    response.request().method(), response.request().uri(), status, detail));
        }
    }

    private Problem readProblem(HttpResponse<String> response) {
        try {
            return response.body() == null || response.body().isBlank()
                    ? Problem.EMPTY
                    : mapper.readValue(response.body(), Problem.class);
        } catch (JacksonException e) {
            return Problem.EMPTY;
        }
    }

    private <T> T read(HttpResponse<String> response, Class<T> type) {
        try {
            return mapper.readValue(response.body(), type);
        } catch (JacksonException e) {
            throw new OrdersApiException("Unreadable %s from %s %s: %s".formatted(type.getSimpleName(),
                    response.request().method(), response.request().uri(), e.getOriginalMessage()), e);
        }
    }

    /** RFC 9457 problem details, only the members shipping reads. */
    record Problem(String type, String title, Integer status, String detail, OrderStatus currentStatus) {
        static final Problem EMPTY = new Problem(null, null, null, null, null);
    }
}
