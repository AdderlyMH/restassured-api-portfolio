package org.example.apitests.model;

import java.util.List;

/** orders-api's paged envelope; {@code sort} is Spring Data's rendering, e.g. {@code "createdAt: DESC"}. */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages,
                              String sort) {
}
