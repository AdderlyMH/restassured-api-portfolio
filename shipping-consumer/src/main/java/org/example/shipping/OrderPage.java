package org.example.shipping;

import java.util.List;

/** One page of orders: the content plus the paging fields shipping uses to walk through all pages. */
public record OrderPage(List<Order> content, int page, int size, long totalElements) {

    public OrderPage {
        content = content == null ? List.of() : List.copyOf(content);
    }
}
